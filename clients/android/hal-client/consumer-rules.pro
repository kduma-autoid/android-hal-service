# Consumer rules of the HAL client SDK.
# Kotlin consumers read the public API (and the @InternalHalApi opt-in) from Kotlin metadata.
-keep class kotlin.Metadata { *; }
-keepattributes RuntimeVisibleAnnotations,Signature,InnerClasses,EnclosingMethod
# Public API of the SDK is referenced by name from app code only; keep the Java-facing interfaces whole.
-keep interface dev.duma.android.hal.client.Cancellable { *; }
-keep interface dev.duma.android.hal.client.Subscription { *; }
-keep public class dev.duma.android.hal.client.HalClient { public *; }
-keep public class dev.duma.android.hal.client.HalClientBuilder { public *; }
