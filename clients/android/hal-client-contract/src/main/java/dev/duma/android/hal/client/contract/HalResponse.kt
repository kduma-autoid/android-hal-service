package dev.duma.android.hal.client.contract

import android.os.BadParcelableException
import android.os.Parcel
import android.os.Parcelable
import java.io.Closeable

/**
 * Outcome of one request (or the body of an event-less reply) from HAL Service to a client.
 *
 * @property ok true for success; then [result] carries the JSON body and the error fields are null.
 * @property errorType name of the service-side error type (e.g. "UNAUTHORIZED"); a String so new types
 *   can be added without a contract change.
 * @property provider plugin id that handled an interface-method call, if any.
 * @property sourceId executor metadata (which executor/plugin instance produced the result), if any.
 *
 * Ownership: [result] may hold a descriptor, so the receiver must read or [close] it (see [HalPayload]).
 * The sender closes its instance after the binder call returns.
 *
 * Parcel layout: `int format (=1)`, `int blockSize` (bytes of everything that follows), then
 * `int ok`, `payload present flag + HalPayload`, `errorCode`, `errorMessage`, `errorType`, `provider`,
 * `sourceId`. Fields may be appended in later formats; a reader skips what it does not know via blockSize.
 */
class HalResponse(
    val ok: Boolean,
    val result: HalPayload? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val errorType: String? = null,
    val provider: String? = null,
    val sourceId: String? = null
) : Parcelable, Closeable {

    override fun close() {
        result?.close()
    }

    override fun describeContents(): Int = result?.describeContents() ?: 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(FORMAT)
        val sizePos = dest.dataPosition()
        dest.writeInt(0) // block size placeholder
        val start = dest.dataPosition()
        dest.writeInt(if (ok) 1 else 0)
        if (result != null) {
            dest.writeInt(1)
            result.writeToParcel(dest, flags)
        } else {
            dest.writeInt(0)
        }
        dest.writeString(errorCode)
        dest.writeString(errorMessage)
        dest.writeString(errorType)
        dest.writeString(provider)
        dest.writeString(sourceId)
        val end = dest.dataPosition()
        dest.setDataPosition(sizePos)
        dest.writeInt(end - start)
        dest.setDataPosition(end)
    }

    override fun toString(): String =
        if (ok) "HalResponse(ok, result=$result, provider=$provider, sourceId=$sourceId)"
        else "HalResponse(error=$errorCode/$errorType: $errorMessage)"

    companion object {
        private const val FORMAT = 1

        /** Success with a JSON [bodyJson] (streamed automatically when large). */
        @JvmStatic
        @JvmOverloads
        fun success(bodyJson: String?, provider: String? = null, sourceId: String? = null): HalResponse =
            HalResponse(true, HalPayload.of(bodyJson), provider = provider, sourceId = sourceId)

        @JvmStatic
        fun failure(code: String, message: String, errorType: String): HalResponse =
            HalResponse(false, null, code, message, errorType)

        @JvmField
        val CREATOR: Parcelable.Creator<HalResponse> = object : Parcelable.Creator<HalResponse> {
            override fun createFromParcel(source: Parcel): HalResponse {
                val format = source.readInt()
                if (format < FORMAT) throw BadParcelableException("Unsupported HalResponse format $format")
                val size = source.readInt()
                val start = source.dataPosition()
                val ok = source.readInt() != 0
                val result = if (source.readInt() != 0) HalPayload.CREATOR.createFromParcel(source) else null
                val response = HalResponse(
                    ok, result,
                    errorCode = source.readString(),
                    errorMessage = source.readString(),
                    errorType = source.readString(),
                    provider = source.readString(),
                    sourceId = source.readString()
                )
                source.setDataPosition(start + size) // skip fields appended by newer formats
                return response
            }

            override fun newArray(size: Int): Array<HalResponse?> = arrayOfNulls(size)
        }
    }
}
