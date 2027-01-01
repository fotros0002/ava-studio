/* Minimal configuration for building libmp3lame 3.100 with the Android NDK.
 * Encodes only: decoder (mpglib) is excluded from the build. */
#ifndef CONFIG_H
#define CONFIG_H

#define HAVE_ERRNO_H 1
#define HAVE_FCNTL_H 1
#define HAVE_INTTYPES_H 1
#define HAVE_LIMITS_H 1
#define HAVE_MEMORY_H 1
#define HAVE_STDINT_H 1
#define HAVE_STDLIB_H 1
#define HAVE_STRINGS_H 1
#define HAVE_STRING_H 1
#define HAVE_SYS_STAT_H 1
#define HAVE_SYS_TYPES_H 1
#define HAVE_UNISTD_H 1
#define HAVE_MEMCPY 1
#define HAVE_STRCHR 1
#define STDC_HEADERS 1
#define TIME_WITH_SYS_TIME 1

/* LAME library build flags */
#define LAME_LIBRARY_BUILD 1
#define NOANALYSIS 1

/* ieee754 types (not provided by Bionic headers) */
#ifndef HAVE_IEEE754_FLOAT32_T
typedef float ieee754_float32_t;
#endif
#ifndef HAVE_IEEE754_FLOAT64_T
typedef double ieee754_float64_t;
#endif

/* Fixed width ints are provided by <stdint.h> on Android */
#define HAVE_INT8_T 1
#define HAVE_INT16_T 1
#define HAVE_INT32_T 1
#define HAVE_INT64_T 1
#define HAVE_UINT8_T 1
#define HAVE_UINT16_T 1
#define HAVE_UINT32_T 1
#define HAVE_UINT64_T 1

/* Disabled features: decoder (mpglib), GTK, vorbis, readline, sndfile, termio */

#endif /* CONFIG_H */
