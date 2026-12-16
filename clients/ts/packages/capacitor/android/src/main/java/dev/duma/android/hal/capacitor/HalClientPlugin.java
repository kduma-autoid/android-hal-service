package dev.duma.android.hal.capacitor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.getcapacitor.JSObject;
import com.getcapacitor.Logger;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import dev.duma.android.hal.client.bridge.BridgeCallback;
import dev.duma.android.hal.client.bridge.HalBridge;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Thin Capacitor adapter over {@link HalBridge}: every {@code @PluginMethod} below is one method of the
 * {@code NativeHalBridge} contract (clients/ts/packages/transport-native), unpacks its JSON arguments,
 * and lets the bridge complete the call. All bridge logic (client instances, tokens, cancellation,
 * event ordering, error codes) lives in {@code hal-client-bridge}; nothing here decides anything.
 *
 * <p>Wire conventions: a rejection is {@code call.reject(message, code)} with the bridge error code;
 * string results are wrapped because Capacitor results must be objects ({@code createClient} ->
 * {@code {clientId}}, {@code getConnectionState} -> {@code {state}}, {@code authRequirement} ->
 * {@code {requirement}}); {@code execute} takes its parameters as JSON text ({@code paramsJson}).
 * Bridge events are forwarded under their contract names ({@code halEvent}, {@code halConnectionState},
 * ...) to the JS listeners added with {@code addListener}.
 */
@CapacitorPlugin(name = "HalClient")
public class HalClientPlugin extends Plugin {

    private static final String TAG = "HalClientPlugin";
    private static final String INVALID_PARAMS = "invalid_params";
    private static final String INTERNAL_ERROR = "internal_error";

    @Nullable
    private volatile HalBridge halBridge;

    @Override
    public void load() {
        // Events arrive on bridge threads. Plugin.notifyListeners reads the listener table that
        // addListener/removeListener calls mutate on Capacitor's plugin thread, so hop onto that
        // thread (Bridge.execute) instead of racing it; it also keeps the order of events.
        halBridge = new HalBridge(getContext().getApplicationContext(), (eventName, payloadJson) -> {
            final JSObject payload;
            try {
                payload = new JSObject(payloadJson);
            } catch (JSONException e) {
                Logger.error(TAG, "Dropping malformed " + eventName + " payload", e);
                return;
            }
            getBridge().execute(() -> notifyListeners(eventName, payload));
        });
    }

    @Override
    protected void handleOnDestroy() {
        HalBridge b = halBridge;
        halBridge = null;
        if (b != null) {
            b.closeAll();
        }
    }

    // ---------------------------------------------------------------- contract methods

    /** Not part of the bridge contract: the JS adapter calls it once per JS context to drop clients a reloaded WebView left behind. */
    @PluginMethod
    public void closeAll(PluginCall call) {
        HalBridge b = halBridge(call);
        if (b == null) return;
        b.closeAll();
        call.resolve();
    }

    @PluginMethod
    public void createClient(PluginCall call) {
        HalBridge b = halBridge(call);
        if (b == null) return;
        b.createClient(call.getData().toString(), new Completion(call, Result.STRING, "clientId"));
    }

    @PluginMethod
    public void closeClient(PluginCall call) {
        HalBridge b = halBridge(call);
        String clientId = required(call, "clientId");
        if (b == null || clientId == null) return;
        b.closeClient(clientId, new Completion(call, Result.VOID, null));
    }

    @PluginMethod
    public void connect(PluginCall call) {
        HalBridge b = halBridge(call);
        String clientId = required(call, "clientId");
        if (b == null || clientId == null) return;
        b.connect(clientId, new Completion(call, Result.VOID, null));
    }

    @PluginMethod
    public void disconnect(PluginCall call) {
        HalBridge b = halBridge(call);
        String clientId = required(call, "clientId");
        if (b == null || clientId == null) return;
        boolean permanent = Boolean.TRUE.equals(call.getBoolean("permanent", false));
        b.disconnect(clientId, permanent, new Completion(call, Result.VOID, null));
    }

    @PluginMethod
    public void getConnectionState(PluginCall call) {
        HalBridge b = halBridge(call);
        String clientId = required(call, "clientId");
        if (b == null || clientId == null) return;
        b.getConnectionState(clientId, new Completion(call, Result.STRING, "state"));
    }

    @PluginMethod
    public void requestToken(PluginCall call) {
        HalBridge b = halBridge(call);
        String clientId = required(call, "clientId");
        JSObject request = call.getObject("request");
        if (b == null || clientId == null) return;
        if (request == null) {
            call.reject("request is required", INVALID_PARAMS);
            return;
        }
        b.requestToken(clientId, request.toString(), new Completion(call, Result.OBJECT, null));
    }

    @PluginMethod
    public void setToken(PluginCall call) {
        HalBridge b = halBridge(call);
        String clientId = required(call, "clientId");
        if (b == null || clientId == null) return;
        // `token` is absent or null to clear it.
        b.setToken(clientId, call.getString("token"), new Completion(call, Result.VOID, null));
    }

    @PluginMethod
    public void execute(PluginCall call) {
        HalBridge b = halBridge(call);
        String clientId = required(call, "clientId");
        String requestId = required(call, "requestId");
        String method = required(call, "method");
        if (b == null || clientId == null || requestId == null || method == null) return;
        b.execute(clientId, requestId, method, call.getString("paramsJson"), new Completion(call, Result.OBJECT, null));
    }

    @PluginMethod
    public void cancel(PluginCall call) {
        HalBridge b = halBridge(call);
        String clientId = required(call, "clientId");
        String requestId = required(call, "requestId");
        if (b == null || clientId == null || requestId == null) return;
        b.cancel(clientId, requestId, new Completion(call, Result.VOID, null));
    }

    @PluginMethod
    public void subscribe(PluginCall call) {
        HalBridge b = halBridge(call);
        String clientId = required(call, "clientId");
        List<String> patterns = patterns(call);
        if (b == null || clientId == null || patterns == null) return;
        b.subscribe(clientId, patterns, new Completion(call, Result.VOID, null));
    }

    @PluginMethod
    public void unsubscribe(PluginCall call) {
        HalBridge b = halBridge(call);
        String clientId = required(call, "clientId");
        List<String> patterns = patterns(call);
        if (b == null || clientId == null || patterns == null) return;
        b.unsubscribe(clientId, patterns, new Completion(call, Result.VOID, null));
    }

    @PluginMethod
    public void authRequirement(PluginCall call) {
        HalBridge b = halBridge(call);
        String clientId = required(call, "clientId");
        String name = required(call, "name");
        String target = required(call, "target");
        if (b == null || clientId == null || name == null || target == null) return;
        b.authRequirement(clientId, name, target, new Completion(call, Result.STRING, "requirement"));
    }

    // ---------------------------------------------------------------- helpers

    /** The bridge, or null after rejecting the call (the plugin was destroyed). */
    @Nullable
    private HalBridge halBridge(PluginCall call) {
        HalBridge b = halBridge;
        if (b == null) {
            call.reject("HalClient plugin is not loaded or was destroyed", INTERNAL_ERROR);
        }
        return b;
    }

    /** A required non-empty string argument, or null after rejecting the call. */
    @Nullable
    private static String required(PluginCall call, String name) {
        String value = call.getString(name);
        if (value == null || value.isEmpty()) {
            call.reject(name + " is required", INVALID_PARAMS);
            return null;
        }
        return value;
    }

    /** The {@code patterns} string array, or null after rejecting the call. */
    @Nullable
    private static List<String> patterns(PluginCall call) {
        Object raw = call.getData().opt("patterns");
        if (!(raw instanceof JSONArray)) {
            call.reject("patterns must be an array of strings", INVALID_PARAMS);
            return null;
        }
        JSONArray array = (JSONArray) raw;
        List<String> out = new ArrayList<>(array.length());
        for (int i = 0; i < array.length(); i++) {
            Object item = array.opt(i);
            if (!(item instanceof String)) {
                call.reject("patterns must be an array of strings", INVALID_PARAMS);
                return null;
            }
            out.add((String) item);
        }
        return out;
    }

    private enum Result {
        /** No result data. */
        VOID,
        /** The bridge result is a JSON object. */
        OBJECT,
        /** The bridge result is a plain string, wrapped as {key: value}. */
        STRING,
    }

    /** Completes a PluginCall from the bridge's callback facade: exactly one of resolve/reject is invoked. */
    private static final class Completion implements BridgeCallback {

        private final PluginCall call;
        private final Result kind;
        private final String key;

        Completion(PluginCall call, Result kind, @Nullable String key) {
            this.call = call;
            this.kind = kind;
            this.key = key;
        }

        @Override
        public void resolve(@Nullable String resultJson) {
            try {
                switch (kind) {
                    case VOID:
                        call.resolve();
                        break;
                    case STRING:
                        call.resolve(new JSObject().put(key, resultJson));
                        break;
                    default:
                        call.resolve(resultJson == null ? new JSObject() : new JSObject(resultJson));
                        break;
                }
            } catch (JSONException e) {
                call.reject("Malformed result from the HAL bridge", INTERNAL_ERROR, e);
            }
        }

        @Override
        public void reject(@NonNull String code, @NonNull String message) {
            call.reject(message, code);
        }
    }
}
