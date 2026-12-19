-keepattributes *Annotation*
-keep class com.lytso.vault.crypto.NativeArgon2 {
    native <methods>;
}
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Service
-keep public class * extends android.app.job.JobService
-keep public class * extends android.service.autofill.AutofillService
-keep public class * extends android.inputmethodservice.InputMethodService
-keep public class * extends android.content.BroadcastReceiver
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
    public static int i(...);
}
-repackageclasses ''
-allowaccessmodification
