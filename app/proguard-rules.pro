# Names are looked up from native code.
-keepclasseswithmembers,includedescriptorclasses class app.farman.** {
    native <methods>;
}
-keepclassmembers class app.farman.speech.** {
    native <methods>;
}

# Useful line numbers in crash reports without the original file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
