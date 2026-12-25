# ProGuard rules for VetraScan
-keep class com.vetrascan.app.** { *; }

# PDFBox optional dependencies (JPEG 2000 support)
-dontwarn com.gemalto.jp2.JP2Decoder
-dontwarn com.gemalto.jp2.JP2Encoder

