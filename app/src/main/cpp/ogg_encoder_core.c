/*
 * AVA Studio — real OGG/Vorbis streaming encoder core (pure C).
 * Implementation over vendored libogg 1.3.5 + libvorbis 1.3.7 (BSD-style).
 */
#include "ogg_encoder_core.h"

#include <ogg/ogg.h>
#include <vorbis/codec.h>
#include <vorbis/vorbisenc.h>

#include <stdlib.h>
#include <string.h>

/* ------------------------------------------------------------------ */
/* Growable byte queue: produced OGG pages land here, callers copy out */
/* ------------------------------------------------------------------ */
typedef struct ByteQueue {
    uint8_t *data;
    size_t   len;
    size_t   cap;
} ByteQueue;

static int bq_append(ByteQueue *q, const uint8_t *src, size_t n) {
    if (n == 0) return AVA_OGG_OK;
    if (q->len + n > q->cap) {
        size_t newCap = q->cap ? q->cap : 4096;
        while (newCap < q->len + n) newCap *= 2;
        uint8_t *grown = (uint8_t *)realloc(q->data, newCap);
        if (!grown) return AVA_OGG_ERR_ALLOC;
        q->data = grown;
        q->cap  = newCap;
    }
    memcpy(q->data + q->len, src, n);
    q->len += n;
    return AVA_OGG_OK;
}

/** Copies up to out_capacity bytes out of the queue; returns bytes copied. */
static size_t bq_read(ByteQueue *q, uint8_t *out, size_t out_capacity) {
    size_t n = q->len < out_capacity ? q->len : out_capacity;
    if (n > 0) {
        memcpy(out, q->data, n);
        memmove(q->data, q->data + n, q->len - n);
        q->len -= n;
    }
    return n;
}

static void bq_free(ByteQueue *q) {
    free(q->data);
    q->data = NULL;
    q->len = 0;
    q->cap = 0;
}

/* ------------------------------------------------------------------ */
/* Encoder state                                                       */
/* ------------------------------------------------------------------ */
struct AvaOggEncoder {
    vorbis_info       vi;
    vorbis_comment    vc;
    vorbis_dsp_state  vd;
    vorbis_block      vb;
    ogg_stream_state  os;

    int      channels;
    int      sample_rate;
    long long total_frames;

    /* header packets are queued into the ogg stream at init; the first
       encode()/flush() call emits them together with the first data pages */
    int      headers_queued;
    int      finished;   /* EOS already flushed */
    int      freed;

    ByteQueue queue;
};

/* Pulls every pending page out of the ogg stream into the queue.
   use_flush=1 uses ogg_stream_flush (forces all data out, incl. EOS page). */
static int drain_stream(AvaOggEncoder *enc, int use_flush) {
    ogg_page page;
    if (use_flush) {
        while (ogg_stream_flush(&enc->os, &page) > 0) {
            int rc = bq_append(&enc->queue, (const uint8_t *)page.header,
                               (size_t)page.header_len);
            if (rc == AVA_OGG_OK)
                rc = bq_append(&enc->queue, (const uint8_t *)page.body,
                               (size_t)page.body_len);
            if (rc != AVA_OGG_OK) return rc;
        }
    } else {
        while (ogg_stream_pageout(&enc->os, &page) > 0) {
            int rc = bq_append(&enc->queue, (const uint8_t *)page.header,
                               (size_t)page.header_len);
            if (rc == AVA_OGG_OK)
                rc = bq_append(&enc->queue, (const uint8_t *)page.body,
                               (size_t)page.body_len);
            if (rc != AVA_OGG_OK) return rc;
        }
    }
    return AVA_OGG_OK;
}

static int queue_headers(AvaOggEncoder *enc) {
    if (enc->headers_queued) return AVA_OGG_OK;
    ogg_packet op_id, op_comment, op_setup;
    /* copies the comment storage into the packets, safe to clear later */
    int rc = vorbis_analysis_headerout(&enc->vd, &enc->vc,
                                       &op_id, &op_comment, &op_setup);
    if (rc != 0) return AVA_OGG_ERR_VORBIS_INIT;
    ogg_stream_packetin(&enc->os, &op_id);
    ogg_stream_packetin(&enc->os, &op_comment);
    ogg_stream_packetin(&enc->os, &op_setup);
    /* header pages must start a fresh page: force a flush so the first
       emitted bytes are exactly the three header packets on page 1 */
    int rc2 = drain_stream(enc, 1);
    if (rc2 != AVA_OGG_OK) return rc2;
    enc->headers_queued = 1;
    return AVA_OGG_OK;
}

/* ------------------------------------------------------------------ */
/* Public API                                                          */
/* ------------------------------------------------------------------ */
int ava_ogg_encoder_init(AvaOggEncoder **out,
                         int sample_rate_hz,
                         int channels,
                         int bitrate_kbps) {
    if (out == NULL || sample_rate_hz <= 0 ||
        channels < 1 || channels > 8 || bitrate_kbps <= 0) {
        return AVA_OGG_ERR_BAD_PARAMS;
    }
    *out = NULL;

    AvaOggEncoder *enc = (AvaOggEncoder *)calloc(1, sizeof(AvaOggEncoder));
    if (!enc) return AVA_OGG_ERR_ALLOC;

    enc->channels   = channels;
    enc->sample_rate = sample_rate_hz;

    vorbis_info_init(&enc->vi);
    vorbis_comment_init(&enc->vc);
    vorbis_comment_add_tag(&enc->vc, "ENCODER", "AVA Studio OggVorbis");

    /* Nominal ABR: Vorbis output is VBR by nature, the requested bitrate
       guides the encoder (documented product behavior — not a hard CBR). */
    long nominal = (long)bitrate_kbps * 1000L;
    int rc = vorbis_encode_init(&enc->vi, channels, sample_rate_hz,
                                -1L, nominal, -1L);
    if (rc != 0) {
        vorbis_comment_clear(&enc->vc);
        vorbis_info_clear(&enc->vi);
        free(enc);
        return AVA_OGG_ERR_VORBIS_INIT;
    }

    if (vorbis_analysis_init(&enc->vd, &enc->vi) != 0 ||
        vorbis_block_init(&enc->vd, &enc->vb) != 0) {
        vorbis_dsp_clear(&enc->vd);
        vorbis_comment_clear(&enc->vc);
        vorbis_info_clear(&enc->vi);
        free(enc);
        return AVA_OGG_ERR_VORBIS_INIT;
    }

    /* Distinct serial per encoder instance (each split part is an
       independent, standalone OGG stream). */
    static long long serial_counter = 0;
    long serial = (long)(0x41564100LL + (serial_counter++ & 0xFFFF));
    if (ogg_stream_init(&enc->os, serial) != 0) {
        vorbis_block_clear(&enc->vb);
        vorbis_dsp_clear(&enc->vd);
        vorbis_comment_clear(&enc->vc);
        vorbis_info_clear(&enc->vi);
        free(enc);
        return AVA_OGG_ERR_ALLOC;
    }

    *out = enc;
    return AVA_OGG_OK;
}

int ava_ogg_encoder_encode(AvaOggEncoder *enc,
                           const int16_t *pcm,
                           int samples_per_channel,
                           uint8_t *out,
                           int out_capacity) {
    if (!enc || enc->freed) return AVA_OGG_ERR_NOT_INIT;
    if (samples_per_channel < 0) return AVA_OGG_ERR_BAD_PARAMS;
    if (enc->finished) return AVA_OGG_ERR_ALREADY_DONE;
    if (samples_per_channel == 0) {
        /* nothing to feed; still hand out queued bytes */
        return (int)bq_read(&enc->queue, out, (size_t)out_capacity);
    }

    int rc = queue_headers(enc);
    if (rc != AVA_OGG_OK) return rc;

    float **buffer = vorbis_analysis_buffer(&enc->vd, samples_per_channel);
    if (!buffer) return AVA_OGG_ERR_ENCODE;
    for (int i = 0; i < samples_per_channel; i++) {
        for (int ch = 0; ch < enc->channels; ch++) {
            buffer[ch][i] = (float)(pcm[i * enc->channels + ch]) / 32768.0f;
        }
    }
    enc->total_frames += samples_per_channel;

    if (vorbis_analysis_wrote(&enc->vd, samples_per_channel) != 0)
        return AVA_OGG_ERR_ENCODE;

    ogg_packet op;
    while (vorbis_analysis_blockout(&enc->vd, &enc->vb) == 1) {
        vorbis_analysis(&enc->vb, NULL);
        vorbis_bitrate_addblock(&enc->vb);
        while (vorbis_bitrate_flushpacket(&enc->vd, &op) == 1) {
            ogg_stream_packetin(&enc->os, &op);
        }
    }

    rc = drain_stream(enc, 0);
    if (rc != AVA_OGG_OK) return rc;
    return (int)bq_read(&enc->queue, out, (size_t)out_capacity);
}

int ava_ogg_encoder_flush(AvaOggEncoder *enc,
                          uint8_t *out,
                          int out_capacity) {
    if (!enc || enc->freed) return AVA_OGG_ERR_NOT_INIT;

    if (!enc->finished) {
        int rc = queue_headers(enc);
        if (rc != AVA_OGG_OK) return rc;
        /* empty write = end of stream; libvorbis emits the tail block(s) */
        if (vorbis_analysis_wrote(&enc->vd, 0) != 0) return AVA_OGG_ERR_ENCODE;

        ogg_packet op;
        while (vorbis_analysis_blockout(&enc->vd, &enc->vb) == 1) {
            vorbis_analysis(&enc->vb, NULL);
            vorbis_bitrate_addblock(&enc->vb);
            while (vorbis_bitrate_flushpacket(&enc->vd, &op) == 1) {
                ogg_stream_packetin(&enc->os, &op);
            }
        }
        rc = drain_stream(enc, 1); /* force: emits every remaining page + EOS */
        if (rc != AVA_OGG_OK) return rc;
        enc->finished = 1;
    }

    return (int)bq_read(&enc->queue, out, (size_t)out_capacity);
}

void ava_ogg_encoder_free(AvaOggEncoder *enc) {
    if (!enc || enc->freed) return;
    enc->freed = 1;
    ogg_stream_clear(&enc->os);
    vorbis_block_clear(&enc->vb);
    vorbis_dsp_clear(&enc->vd);
    vorbis_comment_clear(&enc->vc);
    vorbis_info_clear(&enc->vi);
    bq_free(&enc->queue);
    free(enc);
}

long long ava_ogg_encoder_total_frames(const AvaOggEncoder *enc) {
    return enc ? enc->total_frames : 0;
}
