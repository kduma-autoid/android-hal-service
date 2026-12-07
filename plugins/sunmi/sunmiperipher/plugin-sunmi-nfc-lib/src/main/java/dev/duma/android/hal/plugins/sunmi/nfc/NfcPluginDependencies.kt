package dev.duma.android.hal.plugins.sunmi.nfc

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.sunmi.nfc.INfcListener
import com.sunmi.nfc.Nfc
import com.sunmi.peripheralsdk.NfcManager

internal interface NfcSdk {
    fun init(context: Context, callback: (Boolean) -> Unit)
    fun registerListener(onChanged: (List<Nfc>?) -> Unit): NfcListenerRegistration
    fun switchNfc(sn: String)
    fun setWatermarkAlpha(alpha: Int)
}

internal fun interface NfcListenerRegistration {
    fun unregister()
}

internal object SunmiNfcSdk : NfcSdk {
    override fun init(context: Context, callback: (Boolean) -> Unit) = NfcManager.init(context, callback)
    override fun registerListener(onChanged: (List<Nfc>?) -> Unit): NfcListenerRegistration {
        val listener = object : INfcListener.Stub() {
            override fun onNfcListChanged(nfcList: MutableList<Nfc>?) {
                onChanged(nfcList)
            }
        }
        NfcManager.registerNfcListener(listener)
        return NfcListenerRegistration { NfcManager.unregisterNfcListener(listener) }
    }
    override fun switchNfc(sn: String) { NfcManager.switchNfc(sn) }
    override fun setWatermarkAlpha(alpha: Int) { NfcManager.setNfcWaterMarkAlpha(alpha) }
}

internal fun interface SerialDispatcher {
    fun post(block: () -> Unit)
}

internal class MainThreadSerialDispatcher(
    private val handler: Handler = Handler(Looper.getMainLooper())
) : SerialDispatcher {
    override fun post(block: () -> Unit) { handler.post(block) }
}
