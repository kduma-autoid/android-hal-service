package dev.duma.android.hal.client.example;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.RadioGroup;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import dev.duma.android.hal.client.Cancellable;
import dev.duma.android.hal.client.HalClient;
import dev.duma.android.hal.client.Subscription;
import dev.duma.android.hal.client.core.AuthState;
import dev.duma.android.hal.client.core.ConnectionState;
import dev.duma.android.hal.client.core.HalRuntimeRegistry;

/**
 * The core flow of the example through the Java API only (plain Java, plain framework views): request a token,
 * run commands, listen to events, observe state, close. It is also the "independent Java consumer compiles" check of
 * the SDK. Callbacks arrive on the main thread (the default executor), so views are touched directly.
 */
public class JavaDemoActivity extends Activity {
    private HalClient client;
    private DemoMode mode = FlavorProfile.INSTANCE.getDefaultMode();
    private final List<Subscription> stateSubscriptions = new ArrayList<>();
    private final List<Cancellable> pending = new ArrayList<>();
    private Subscription eventSubscription;

    private TextView states;
    private TextView log;
    private ConnectionState connection;
    private AuthState auth;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_java_demo);
        states = findViewById(R.id.java_states);
        log = findViewById(R.id.java_log);

        RadioGroup group = findViewById(R.id.java_mode_group);
        findViewById(R.id.java_mode_standalone).setEnabled(HalRuntimeRegistry.getLocalRuntime() != null);
        group.check(radioFor(mode));
        group.setOnCheckedChangeListener((g, id) -> {
            DemoMode selected = modeFor(id);
            if (selected != mode) {
                mode = selected;
                openClient();
            }
        });

        Button requestToken = findViewById(R.id.java_request_token);
        requestToken.setOnClickListener(v -> requestToken());
        findViewById(R.id.java_echo).setOnClickListener(v -> echo());
        findViewById(R.id.java_emit).setOnClickListener(v -> emit());
        findViewById(R.id.java_listen).setOnClickListener(v -> listen());
        findViewById(R.id.java_stop).setOnClickListener(v -> stopListening());
        findViewById(R.id.java_close).setOnClickListener(v -> closeClient());

        openClient();
    }

    /** Closes the previous client (if any) and builds one for the selected mode, with state listeners attached. */
    private void openClient() {
        closeClient();
        connection = null;
        auth = null;
        try {
            client = ExampleClients.create(this, mode);
        } catch (IllegalStateException e) {
            append("Cannot create client: " + e.getMessage());
            renderStates();
            return;
        }
        append("Client created, mode " + mode);
        // Each listener delivers the current value first, then every change.
        stateSubscriptions.add(client.addConnectionStateListener(state -> {
            connection = state;
            renderStates();
        }));
        stateSubscriptions.add(client.addAuthStateListener(state -> {
            auth = state;
            renderStates();
        }));
    }

    private void requestToken() {
        if (client == null) return;
        pending.add(client.requestTokenAsync(
                token -> append("Token granted for " + token.getPermissions()),
                error -> append("Token request failed: " + error.getCode() + " " + error.getMessage())));
    }

    private void echo() {
        if (client == null) return;
        TextView input = findViewById(R.id.java_text);
        execute("demo.echo", json("text", input.getText().toString()));
    }

    private void emit() {
        execute("demo.emit", json("message", "hello from Java"));
    }

    private void execute(String method, String paramsJson) {
        if (client == null) return;
        pending.add(client.executeAsync(
                method,
                paramsJson,
                result -> append(method + " -> " + result.getBody()
                        + " (provider=" + result.getProvider()
                        + ", sourceId=" + result.getSourceId()
                        + ", executedLocally=" + result.getExecutedLocally() + ")"),
                error -> append(method + " failed: " + error.getCode() + " " + error.getMessage())));
    }

    private void listen() {
        if (client == null || eventSubscription != null) return;
        eventSubscription = client.on(
                "demo.*",
                event -> append("Event " + event.getName() + " from " + event.getSource() + ": " + event.getData()),
                error -> {
                    append("Event stream ended: " + error.getCode() + " " + error.getMessage());
                    eventSubscription = null;
                });
        append("Listening to demo.*");
    }

    private void stopListening() {
        if (eventSubscription == null) return;
        eventSubscription.close();
        eventSubscription = null;
        append("Stopped listening");
    }

    private void closeClient() {
        stopListening();
        for (Subscription s : stateSubscriptions) s.close();
        stateSubscriptions.clear();
        for (Cancellable c : pending) c.cancel();
        pending.clear();
        if (client != null) {
            client.close();
            client = null;
            append("Client closed");
        }
    }

    @Override
    protected void onDestroy() {
        closeClient();
        super.onDestroy();
    }

    private void renderStates() {
        states.setText("Connection: " + (connection == null ? "-" : connection.name())
                + "\nAuthorization: " + (auth == null ? "-" : auth.name()));
    }

    private void append(String line) {
        log.setText(line + "\n" + log.getText());
    }

    private static String json(String key, String value) {
        try {
            return new JSONObject().put(key, value).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int radioFor(DemoMode mode) {
        switch (mode) {
            case REMOTE:
                return R.id.java_mode_remote;
            case STANDALONE:
                return R.id.java_mode_standalone;
            default:
                return R.id.java_mode_hybrid;
        }
    }

    private static DemoMode modeFor(int radioId) {
        if (radioId == R.id.java_mode_remote) return DemoMode.REMOTE;
        if (radioId == R.id.java_mode_standalone) return DemoMode.STANDALONE;
        return DemoMode.HYBRID;
    }
}
