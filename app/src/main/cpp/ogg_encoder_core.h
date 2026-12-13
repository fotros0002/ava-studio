#ifndef AVA_OGG_ENCODER_CORE_H
#define AVA_OGG_ENCODER_CORE_H

/*
 * AVA Studio — real OGG/Vorbis streaming encoder core (pure C).
 *
 * Wraps libvorbis (vorbisenc) + libogg into a push-PCM / pull-bytes API with
 * an internal pending-byte queue, so callers never lose a produced page when
 * their output buffer is smaller than the data generated in one step.
 *
 * The library is vendored (libogg 1.3.5, libvorbis 1.3.7, both BSD-style
 * licenses — see cpp/ogg/COPYING and cpp/vorbis/COPYING).
 */

#include <stdint.h>
#include <stddef.h>

typedef struct AvaOggEncoder AvaOggEncoder;

/* Result codes: 0 = success, negative = error. */
enum {
    AVA_OGG_OK                =  0,
    AVA_OGG_ERR_BAD_PARAMS    = -1,
    AVA_OGG_ERR_VORBIS_INIT   = -2,
    AVA_OGG_ERR_ALLOC         = -3,
    AVA_OGG_ERR_NOT_INIT      = -4,
    AVA_OGG_ERR_ENCODE        = -5,
    AVA_OGG_ERR_ALREADY_DONE  = -6
};

/**
 * Creates an encoder writing an independent OGG/Vorbis stream.
 * Bitrate is applied as nominal ABR (Vorbis is inherently VBR; the actual
 * bitrate hovers around the nominal value — callers must treat it as a guide).
 *
 * @param out receives the encoder handle; NULL on failure with the code returned.
 */
int ava_ogg_encoder_init(AvaOggEncoder **out,
                         int sample_rate_hz,
                         int channels,
                         int bitrate_kbps);

/**
 * Feeds interleaved PCM16 samples and produces as many OGG page bytes as are
 * available (header pages are emitted with the first call).
 *
 * @param pcm interleaved samples, frames * channels entries
 * @param samples_per_channel frames in this chunk
 * @param out destination buffer
 * @return bytes written to out (0 when everything is still buffered),
 *         negative AVA_OGG_ERR_* on error.
 */
int ava_ogg_encoder_encode(AvaOggEncoder *enc,
                           const int16_t *pcm,
                           int samples_per_channel,
                           uint8_t *out,
                           int out_capacity);

/**
 * Finalizes the stream (EOS page) and drains all remaining bytes.
 * Call repeatedly until it returns 0; every call also emits leftover queue
 * bytes first, so a small out buffer just means more round trips.
 *
 * @return bytes written (0 when the stream is fully drained), negative on error.
 */
int ava_ogg_encoder_flush(AvaOggEncoder *enc,
                          uint8_t *out,
                          int out_capacity);

/** Releases all native resources (safe to call with NULL). */
void ava_ogg_encoder_free(AvaOggEncoder *enc);

/** Total PCM frames pushed so far (for verification/logging). */
long long ava_ogg_encoder_total_frames(const AvaOggEncoder *enc);

#endif /* AVA_OGG_ENCODER_CORE_H */
