# MP3 Encoding

<div dir="rtl">

## چرا LAME؟

اندروید هیچ رمزگذار MP3 سیستمی ندارد (MediaCodec فقط AAC و غیره را encode می‌کند).
LAME 3.100 مرجع و باکیفیت‌ترین رمزگذار MP3 متن‌باز است و مجوز LGPL-2.0 آن برای استفاده در
اپلیکیشن (با انتشار سورس و لینک جدا) قابل رعایت است. پسوند جعلی ممنوع است — خروجی AVA
MP3 واقعی با هدر MPEG-1 Layer III است.

## یکپارچه‌سازی

- سورس `libmp3lame` در `app/src/main/cpp/lame/` همراه مخزن است (mpglib/decoder حذف شده؛
  `mpglib_interface.c` از build خارج است).
- `config.h` دستی برای Bionic: تایپ‌های ieee754/ints، `LAME_LIBRARY_BUILD`، `NOANALYSIS`.
- `mp3_encoder_jni.c` چهار تابع JNI دارد: `nativeInit` (sampleRate, channels, bitrate → handle)؛
  `nativeEncode` (PCM16 interleaved → بافر MP3، با `GetPrimitiveArrayCritical` برای پرهیز از کپی)؛
  `nativeFlush`؛ `nativeClose`.
- CMake برای سه ABI: `arm64-v8a`, `armeabi-v7a`, `x86_64` با `-O2 -w -DHAVE_CONFIG_H`.
- کلاس `StreamingMp3Encoder` خروجی را استریمی به فایل می‌نویسد (بافر 72KB، flush حلقه‌ای).

## کیفیت

| حالت | مقدار |
| --- | --- |
| Bitrate پیش‌فرض | 192 kbps CBR |
| گزینه‌ها | 128 / 192 / 320 kbps |
| Sample rate | 44100 یا 48000 (قابل انتخاب) |
| کانال | Mono (پیش‌فرض) / Stereo |
| LAME quality | 2 (کیفیت بالا) |
| VBR | خاموش (CBR برای سازگاری مدت‌زمان دقیق) |

## رعایت LGPL

- سورس کامل بخش استفاده‌شده در مخزن عمومی موجود است (THIRD_PARTY.md).
- کتابخانه به‌صورت `.so` جدا (`libava_mp3.so`) لینک شده و مستقل از کد اپلیکیشن قابل جابه‌جایی است.
- هر تغییر در سورس LAME باید با LGPL منتشر شود.

</div>
