
# Parcelables are also resolved reflectively by Parcel (readParcelable/Bundle): keep their CREATOR.
-keepclassmembers class dev.duma.android.hal.client.contract.HalPayload { public static final android.os.Parcelable$Creator CREATOR; }
-keepclassmembers class dev.duma.android.hal.client.contract.HalResponse { public static final android.os.Parcelable$Creator CREATOR; }
