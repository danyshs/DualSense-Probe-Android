/*
 * usbfs isochronous audio for Direct USB (FACTS P2, P3, P63, P64).
 *
 * One call streams or records one bounded run on the connection's usbfs fd -
 * the fd Android's UsbDeviceConnection hands out (P7). Every wait is bounded,
 * the stop flag is checked at least once per poll interval, and a stalled run
 * times out instead of hanging.
 *
 * The usbfs ABI here comes from the ledger row P63 plus the API's public
 * semantics; no kernel header was copied. Where P63 does not spell a detail
 * out (the field order before the packet descriptors, the ioctl numbers, the
 * behaviour of a cancelled packet), it is derived from that public ABI and
 * says so in a comment. A wrong guess fails loudly - ENOTTY or an errno -
 * never silently.
 */

#include <assert.h>
#include <errno.h>
#include <jni.h>
#include <poll.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <unistd.h>

// the bounds a run lives inside; names and values keep in step with :pad Limits
enum {
    URB_TYPE_ISO = 0,       // P63
    URB_ISO_ASAP = 0x02,    // P63: schedule on the first free frame
    OUT_PACKET_BYTES = 384, // P3: 4 channels x 2 bytes x 48 frames
    IN_PACKET_BYTES = 192,  // P3: 2 channels x 2 bytes x 48 frames
    PACKETS_PER_URB_MAX = 8, // Limits.ISO_PACKETS_PER_URB
    URBS_IN_FLIGHT_MAX = 8,  // Limits.ISO_URBS_IN_FLIGHT
    // P3: one packet per millisecond, so a run holds at most this many packets
    PACKETS_RUN_MAX = 10000, // Limits.AUDIO_TEST_DURATION_MS_MAX in packets
    // how many runs may be live at once (IsoNative.ISO_SLOTS): a solo run, plus the raw
    // full-duplex card's second stream. Slots keep one run's stop from reaching the other's loop.
    RUN_SLOTS_MAX = 2,
    POLL_INTERVAL_MS = 10,
    STALL_TIMEOUT_MS = 1000, // Limits.ISO_STALL_TIMEOUT_MS
};

// One packet slot as P63 reports it: the length requested, what actually
// moved, and the packet's status (0 = clean).
struct packet_desc {
    uint32_t length;
    uint32_t actual_length;
    int32_t status;
};

/*
 * The head of a usbfs iso URB as the kernel reads it. P63 pins the structural
 * half: the packet descriptors sit immediately after this head, one per
 * packet, and packet k's data starts at the sum of the requested lengths of
 * packets 0..k-1. The order of the earlier fields is the public ABI's own; if
 * it ever disagreed with the kernel, submits would fail with an errno, not
 * misbehave quietly.
 */
struct urb_head {
    uint8_t type;          // URB_TYPE_ISO (P63)
    uint8_t endpoint;      // 0x01 OUT, 0x82 IN (P2)
    int32_t status;
    uint32_t flags;        // URB_ISO_ASAP (P63)
    void *buffer;          // this URB's packets, back to back
    int32_t buffer_length; // packets in this URB x packet bytes
    int32_t actual_length;
    int32_t start_frame;   // not used: ASAP takes the first free frame
    int32_t packet_count;  // the ABI's number_of_packets
    uint32_t signr;        // no signal wanted
    void *context;         // how a reap names which URB finished
};

// A whole URB: the head, then its packet descriptors in place (P63), then our
// own queued flag, which sits past everything the kernel looks at.
struct urb {
    struct urb_head head;
    struct packet_desc packet[PACKETS_PER_URB_MAX];
    int queued; // our bookkeeping: this URB may be with the kernel
};

// the derived layout, pinned so a quiet compiler change cannot move memory
// the kernel indexes; a mismatch with the real ABI shows up as an errno, not
// corruption we write off as noise
_Static_assert(sizeof(struct urb_head) == 56, "usbfs URB head layout");
_Static_assert(sizeof(struct packet_desc) == 12, "usbfs packet desc layout");
_Static_assert(sizeof(struct urb) == 160, "usbfs URB layout");

/*
 * The three ioctls P63 names, with numbers from the public _IOC encoding
 * (dir, size, 'U', nr), applied to the payloads those calls carry: SUBMIT
 * passes the URB (the kernel spells it _IOR, kept for compatibility), DISCARD
 * passes nothing, REAP hands back a URB pointer. Derived, not copied; the
 * first call on the pad returns ENOTTY if the encoding ever disagrees, which
 * is exactly how a guess here should fail.
 */
#define IOCTL_ISO_SUBMIT _IOR('U', 10, struct urb_head)
#define IOCTL_ISO_DISCARD _IO('U', 11)
#define IOCTL_ISO_REAP _IOW('U', 13, void *)

/*
 * release()'s way into a running loop: set from any thread and seen on the
 * engine's next pass, which never takes longer than one poll interval. A slot
 * is scoped to one run (a solo run owns slot 0; full duplex keeps slot 1 for
 * its OUT worker), so a starting run cannot erase another's stop, and stopping
 * one direction never stops the other.
 */
static volatile sig_atomic_t stop_requested[RUN_SLOTS_MAX] = {0};

// One run's whole life: the run record, the URBs and their packet buffers are
// one block, freed (or deliberately not) on a single exit path.
struct run {
    unsigned char *block; // the whole allocation, for the one exit path
    struct urb *urb;      // URBS_IN_FLIGHT_MAX of these
    unsigned char *pool; // one packet-buffer area per URB
    int fd;
    int endpoint;
    int packet_bytes;
    int slot; // this run's own stop flag in stop_requested
    int packets_total;
    int packets_sent;
    int in_flight;     // <= URBS_IN_FLIGHT_MAX: URBs the kernel may hold
    int shorts_written; // IN: samples copied out so far
    int leaked;         // the kernel may still write this block: never freed
    short *dst;         // IN: where reaped packets land; NULL on OUT
    const short *src;   // OUT: where submitted packets come from; NULL on IN
};

// P2: bit 7 of the address says which way an endpoint streams.
static int endpoint_is_in(int endpoint) {
    return (endpoint & 0x80) != 0;
}

// Refills one reaped URB with its next window and puts it back to the kernel.
// Returns 0, or -errno when the submit is refused.
static int submit_next_urb(struct run *run, struct urb *urb) {
    assert(!urb->queued);
    assert(run->packets_sent < run->packets_total);
    // the last window may be short: a run is whole packets, not whole URBs
    const int left = run->packets_total - run->packets_sent;
    const int count = (left < PACKETS_PER_URB_MAX) ? left : PACKETS_PER_URB_MAX;
    for (int k = 0; k < count; k++) {
        urb->packet[k].length = (uint32_t)run->packet_bytes;
        urb->packet[k].actual_length = 0;
        urb->packet[k].status = 0;
        // P63: packet k sits at the sum of the requested lengths before it
    }
    if (run->src != NULL) {
        // packets are contiguous 1 ms windows, so memcpy straight out of src
        memcpy(urb->head.buffer,
               (const unsigned char *)run->src +
                   (size_t)run->packets_sent * (size_t)run->packet_bytes,
               (size_t)count * (size_t)run->packet_bytes);
    }
    urb->head.buffer_length = (int32_t)(count * run->packet_bytes);
    urb->head.status = 0;
    urb->head.packet_count = count;
    urb->queued = 1;
    if (ioctl(run->fd, IOCTL_ISO_SUBMIT, &urb->head) != 0) {
        urb->queued = 0;
        return -errno;
    }
    run->packets_sent += count;
    run->in_flight += 1;
    assert(run->in_flight <= URBS_IN_FLIGHT_MAX);
    return 0;
}

// Waits at most [wait_ms] for a finished URB (P63: poll says POLLOUT when one
// is done) and reaps it without blocking again. 0 = reaped, 1 = none ready,
// -errno = the reap itself failed.
static int reap_one(struct run *run, int wait_ms, struct urb **done) {
    struct pollfd pfd = { .fd = run->fd, .events = POLLOUT, .revents = 0 };
    // a poll error is not fatal by itself; the reap below still gets its turn
    (void)poll(&pfd, 1, wait_ms);
    void *which = NULL;
    if (ioctl(run->fd, IOCTL_ISO_REAP, &which) != 0) {
        // P63: EAGAIN is the "nothing finished yet" answer, not an error
        return (errno == EAGAIN) ? 1 : -errno;
    }
    struct urb *urb = (struct urb *)which;
    // context was set to the URB's own address, so this cast is a lookup,
    // not a guess about what came back
    assert(urb >= run->urb && urb < run->urb + URBS_IN_FLIGHT_MAX);
    assert(urb->queued);
    urb->queued = 0;
    run->in_flight -= 1;
    assert(run->in_flight >= 0);
    *done = urb;
    return 0;
}

// Reads a reaped URB: clean packets count as ok, others do not, and an IN run
// appends what actually arrived. Frames never fail the run by themselves.
static void harvest(struct run *run, struct urb *urb, int *packets_ok) {
    const int count = urb->head.packet_count;
    assert(count >= 1 && count <= PACKETS_PER_URB_MAX);
    for (int k = 0; k < count; k++) {
        if (urb->packet[k].status != 0) continue;
        *packets_ok += 1;
        if (run->dst == NULL) continue;
        // P63: packet k starts at the sum of requested lengths before it,
        // contiguous here because every request is the same size
        uint32_t want = urb->packet[k].actual_length;
        assert(want <= urb->packet[k].length);
        if (want > (uint32_t)run->packet_bytes) want = (uint32_t)run->packet_bytes;
        memcpy(run->dst + run->shorts_written,
               urb->head.buffer + (size_t)k * (size_t)run->packet_bytes,
               (size_t)want);
        run->shorts_written += (int)(want / 2);
    }
}

/*
 * The end of a run the kernel would not finish: cancel what is in flight and
 * reap it, because P63 says a cancelled URB must still be reaped before its
 * memory is reused. Cancelling keeps each URB's queued flag: a reap may still
 * hand it back. If the kernel still holds URBs after one more stall window,
 * the block is marked leaked and never freed - losing one fixed-size block
 * beats handing the kernel memory to overwrite.
 */
static int cancel_and_drain(struct run *run) {
    for (int i = 0; i < URBS_IN_FLIGHT_MAX; i++) {
        if (!run->urb[i].queued) continue;
        // an EBADF here is fine: a closed fd means the kernel already
        // cancelled everything at close and holds nothing of ours
        (void)ioctl(run->fd, IOCTL_ISO_DISCARD, &run->urb[i].head);
    }
    int waited_ms = 0;
    while (run->in_flight > 0) {
        struct urb *done = NULL;
        const int rc = reap_one(run, POLL_INTERVAL_MS, &done);
        if (rc < 0) break; // the fd is gone; the kernel holds nothing
        if (rc == 1) {
            waited_ms += POLL_INTERVAL_MS;
            if (waited_ms >= STALL_TIMEOUT_MS) break;
            continue;
        }
        // a cancelled packet is not harvested and never counts as ok
    }
    if (run->in_flight > 0) run->leaked = 1;
    return -EIO;
}

/*
 * The whole run: fill the pipeline, then requeue each URB the moment it comes
 * back, until every packet is through or the stop flag asks out. Each stretch
 * without a reap adds one poll interval of idle; a run idle for the stall
 * window gives up rather than hangs.
 */
static int engine_stream(struct run *run) {
    int packets_ok = 0;
    int idle_ms = 0;
    int failed = 0;
    while (run->packets_total - run->packets_sent > 0 && run->in_flight < URBS_IN_FLIGHT_MAX &&
           stop_requested[run->slot] == 0) {
        struct urb *urb = &run->urb[run->in_flight];
        if (submit_next_urb(run, urb) != 0) {
            failed = 1;
            break;
        }
    }
    while (run->in_flight > 0) {
        struct urb *done = NULL;
        const int rc = reap_one(run, POLL_INTERVAL_MS, &done);
        if (rc < 0) {
            failed = 1;
            break;
        }
        if (rc == 1) {
            idle_ms += POLL_INTERVAL_MS;
            if (idle_ms >= STALL_TIMEOUT_MS) {
                failed = 1;
                break;
            }
            continue;
        }
        idle_ms = 0;
        // reap_one's contract: a 0 return means *done is the finished URB
        assert(done != NULL);
        harvest(run, done, &packets_ok);
        if (stop_requested[run->slot] == 0 && run->packets_total - run->packets_sent > 0) {
            if (submit_next_urb(run, done) != 0) {
                failed = 1;
                break;
            }
        }
    }
    return (failed != 0) ? cancel_and_drain(run) : packets_ok;
}

// One allocation per call: the run record, the URBs, then one packet-buffer
// area per URB. Cooked or refused, one exit path frees (or leaks on purpose).
static struct run *run_new(int fd, int endpoint, int packet_bytes, int packets_total,
                           const short *src, short *dst) {
    const size_t block_bytes = sizeof(struct run) +
                               sizeof(struct urb) * URBS_IN_FLIGHT_MAX +
                               (size_t)packet_bytes * PACKETS_PER_URB_MAX * URBS_IN_FLIGHT_MAX;
    struct run *run = calloc(1, block_bytes);
    if (run == NULL) return NULL;
    run->block = (unsigned char *)run;
    run->urb = (struct urb *)(run->block + sizeof(struct run));
    run->pool = run->block + sizeof(struct run) + sizeof(struct urb) * URBS_IN_FLIGHT_MAX;
    run->fd = fd;
    run->endpoint = endpoint;
    run->packet_bytes = packet_bytes;
    run->packets_total = packets_total;
    run->src = src;
    run->dst = dst;
    for (int i = 0; i < URBS_IN_FLIGHT_MAX; i++) {
        struct urb *urb = &run->urb[i];
        urb->head.type = (uint8_t)URB_TYPE_ISO;
        urb->head.endpoint = (uint8_t)endpoint;
        urb->head.flags = (uint32_t)URB_ISO_ASAP;
        urb->head.context = urb;
        urb->head.buffer =
            run->pool + (size_t)i * (size_t)packet_bytes * PACKETS_PER_URB_MAX;
    }
    return run;
}

// The one free: an un-leaked run gives its block back exactly once.
static jint finish(struct run *run, jint result) {
    if (run->leaked == 0) free(run->block);
    return result;
}

/*
 * One whole run in one call: one packet per millisecond of 48 kHz audio (P3).
 * Out streams the array, In fills it. Returns the packets that came back
 * clean, or a negative errno.
 */
static jint stream_or_record(JNIEnv *env, jint fd, jint endpoint, jint packet_bytes,
                             jint samples_per_packet, jint slot, int is_out, jshortArray samples) {
    const jsize sample_count = (*env)->GetArrayLength(env, samples);
    const int direction_ok = is_out ? !endpoint_is_in(endpoint) : endpoint_is_in(endpoint);
    if (fd <= 0 || endpoint <= 0 || slot < 0 || slot >= RUN_SLOTS_MAX || !direction_ok ||
        sample_count <= 0 || sample_count % samples_per_packet != 0 ||
        sample_count / samples_per_packet > PACKETS_RUN_MAX) {
        return -EINVAL;
    }
    jshort *src = NULL;
    short *dst = NULL;
    if (is_out) {
        src = malloc((size_t)sample_count * sizeof(jshort));
        if (src == NULL) return -ENOMEM;
        (*env)->GetShortArrayRegion(env, samples, 0, sample_count, src);
    } else {
        dst = malloc((size_t)sample_count * sizeof(short));
        if (dst == NULL) return -ENOMEM;
        memset(dst, 0, (size_t)sample_count * sizeof(short));
    }
    struct run *run = run_new((int)fd, (int)endpoint, (int)packet_bytes,
                              (int)(sample_count / samples_per_packet), (const short *)src, dst);
    if (run == NULL) {
        free(src);
        free(dst);
        return -ENOMEM;
    }
    run->slot = (int)slot;
    // each run owns its slot, so it starts runnable without erasing another run's stop
    stop_requested[run->slot] = 0;
    const jint result = engine_stream(run);
    if (result >= 0 && dst != NULL) {
        // only what arrived is handed back; the rest of the run stays zeroed
        (*env)->SetShortArrayRegion(env, samples, 0, run->shorts_written, dst);
    }
    free(src);
    free(dst);
    return finish(run, result);
}

JNIEXPORT jint JNICALL
Java_dev_dsprobe_app_audio_IsoNative_isoOutStart(JNIEnv *env, jclass kind, jint fd, jint endpoint,
                                                 jshortArray pcm, jint slot) {
    (void)kind;
    return stream_or_record(env, fd, endpoint, OUT_PACKET_BYTES, OUT_PACKET_BYTES / 2, slot, 1,
                             pcm);
}

JNIEXPORT jint JNICALL
Java_dev_dsprobe_app_audio_IsoNative_isoInRecord(JNIEnv *env, jclass kind, jint fd, jint endpoint,
                                                 jshortArray out, jint slot) {
    (void)kind;
    return stream_or_record(env, fd, endpoint, IN_PACKET_BYTES, IN_PACKET_BYTES / 2, slot, 0, out);
}

// release()'s break into every running loop, both slots; see the stop_requested comment.
JNIEXPORT void JNICALL
Java_dev_dsprobe_app_audio_IsoNative_isoStop(JNIEnv *env, jclass kind) {
    (void)env;
    (void)kind;
    for (int slot = 0; slot < RUN_SLOTS_MAX; slot++) stop_requested[slot] = 1;
}
