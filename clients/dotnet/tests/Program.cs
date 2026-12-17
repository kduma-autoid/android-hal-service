using System.Runtime.CompilerServices;
using System.Text.Json;
using KDuma.AutoId.Hal.Client;

static void Check(bool ok, [CallerArgumentExpression(nameof(ok))] string? expression = null)
{
    if (!ok) throw new Exception($"Failed: {expression}");
}

static async Task<T> Throws<T>(Func<Task> run) where T : Exception
{
    try { await run(); }
    catch (T expected) { return expected; }
    throw new Exception($"Expected {typeof(T).Name}.");
}

var options = new HalClientOptions { ClientId = "test", RequestedPermissions = ["demo"] };
options.LocalRoutePrefixes.Add("demo", "demo.alpha");
var config = JsonElement.Parse(options.ToNativeJson());
Check(config.GetProperty("clientId").GetString() == "test");
Check(config.GetProperty("requestedPermissions")[0].GetString() == "demo");
Check(config.GetProperty("localRoutePrefixes").GetProperty("demo").GetString() == "demo.alpha");
Check(config.GetProperty("commandTimeoutMs").GetInt64() == 30000);
Check(config.GetProperty("tokenRequestTimeoutMs").GetInt64() == 75000);
Check(config.GetProperty("maxReconnectDelayMs").GetInt64() == 30000);
Check(config.GetProperty("mode").GetString() == "AUTO");
Check(!config.TryGetProperty("token", out _) && !config.TryGetProperty("serviceKey", out _));
options.Mode = HalMode.RemoteOnly;
await Throws<ArgumentException>(() => Task.FromResult(options.ToNativeJson()));
options.LocalRoutePrefixes.Clear();
Check(JsonElement.Parse(options.ToNativeJson()).GetProperty("mode").GetString() == "REMOTE_ONLY");
options.CommandTimeout = TimeSpan.Zero;
await Throws<ArgumentOutOfRangeException>(() => Task.FromResult(options.ToNativeJson()));

var native = new FakeClient();
using var client = new HalClient(native);
await client.ConnectAsync();
await Throws<ArgumentException>(() => client.RequestTokenAsync([]));
await Throws<ArgumentException>(() => client.RequestTokenAsync([" "]));
var token = await client.RequestTokenAsync(["demo"]);
Check(native.Arguments == """["demo"]""");
Check(token.Token == "test-token" && token.Permissions.SequenceEqual(["demo"]));
Check(token.ExpiresAt == DateTimeOffset.UnixEpoch);
Check(!token.ToString()!.Contains(token.Token));
await client.RequestTokenAsync();
Check(native.Arguments is null);
await client.AuthenticateAsync(token.Token);
Check(native.Arguments == token.Token);

var echo = client.ExecuteAsync("demo.echo", new { text = "hello" });
Check(native.Method == "demo.echo" && native.Arguments == """{"text":"hello"}""");
native.Pending.OnSuccess("""{"body":{"text":"hello"},"provider":"demo.alpha","sourceId":"local","executedLocally":true}""");
var result = await echo;
Check(result.Body.GetProperty("text").GetString() == "hello");
Check(result is { Provider: "demo.alpha", SourceId: "local", ExecutedLocally: true });

var offline = JsonElement.Parse(File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "offline-describe.json")));
foreach (var key in new[] { "describe", "status" })
{
    var command = key == "describe" ? client.GetDescribeAsync() : client.GetStatusAsync();
    Check(native.Method == "system." + key && native.Arguments is null);
    var body = offline.GetProperty(key).GetProperty("result");
    native.Pending.OnSuccess($$"""{"body":{{body.GetRawText()}},"executedLocally":true}""");
    Check(JsonElement.DeepEquals((await command).Body, body));
}

var failed = client.ExecuteAsync("printer.print");
var calls = native.Calls;
native.Pending.OnError("plugin_error", "Failed", "UNAUTHORIZED");
var error = await Throws<HalException>(() => failed);
Check(error is { Code: "plugin_error", ErrorType: "UNAUTHORIZED" } and not HalUnauthorizedException);
Check(native.Calls == calls);
failed = client.ExecuteAsync("printer.print");
native.Pending.OnError("timeout", "Timed out", null);
await Throws<HalTimeoutException>(() => failed);

using var cts = new CancellationTokenSource();
var cancelled = client.ExecuteAsync("demo.echo", cts.Token);
Check(native.Arguments is null);
cts.Cancel();
native.Pending.OnSuccess("""{"body":null,"executedLocally":false}""");
Check((await Throws<OperationCanceledException>(() => cancelled)).CancellationToken == cts.Token);
Check(native.Cancellations == 1);
calls = native.Calls;
await Throws<OperationCanceledException>(() => client.ConnectAsync(cts.Token));
Check(native.Calls == calls);

HalEvent? received = null;
HalException? rejected = null;
var subscription = client.Subscribe("demo.notice", ev => received = ev, err => rejected = err);
native.Pending.OnSuccess("""{"name":"demo.notice","data":42,"source":"demo.alpha","sourceId":"svc","buildVersionCode":3}""");
Check(received is { Name: "demo.notice", Source: "demo.alpha", SourceId: "svc", BuildVersionCode: 3 });
Check(received!.Data.GetInt32() == 42);
native.Pending.OnError("forbidden", "Denied", null);
Check(rejected is HalForbiddenException);
subscription.Dispose();
subscription.Dispose();
Check(native.Cancellations == 2);

string? state = null;
using (client.OnConnectionStateChanged(value => state = value))
{
    native.Pending.OnSuccess("\"CONNECTED\"");
    Check(state == "CONNECTED");
}
var inflight = client.ExecuteAsync("demo.echo");
client.Dispose();
client.Dispose();
Check(native.Closes == 1);
Check((await Throws<HalException>(() => inflight)).Code == "disposed");
await Throws<ObjectDisposedException>(() => client.ConnectAsync());
Console.WriteLine("HAL managed client tests passed.");

sealed class FakeClient : INativeClient
{
    public int Calls, Cancellations, Closes;
    public string? Arguments, Method;
    public HalCallback Pending = null!;

    private Action Start(HalCallback callback, string? args = null)
    {
        Calls++;
        Arguments = args;
        Pending = callback;
        return () => Cancellations++;
    }

    public Action Execute(string method, string? parametersJson, HalCallback callback)
    {
        Method = method;
        return Start(callback, parametersJson);
    }

    public Action RequestToken(string? permissionsJson, HalCallback callback)
    {
        var cancel = Start(callback, permissionsJson);
        callback.OnSuccess("""{"token":"test-token","permissions":["demo"],"expiresAt":0}""");
        return cancel;
    }

    public Action Authenticate(string token, HalCallback callback)
    {
        var cancel = Start(callback, token);
        callback.OnSuccess("null");
        return cancel;
    }

    public Action Connect(HalCallback callback) => Authenticate("", callback);
    public Action Subscribe(string pattern, HalCallback callback) => Start(callback, pattern);
    public Action ObserveConnection(HalCallback callback) => Start(callback);
    public Action ObserveAuth(HalCallback callback) => Start(callback);
    public Action ObserveProviders(HalCallback callback) => Start(callback);
    public void ClearToken() { }
    public void Disconnect() { }
    public void Dispose()
    {
        Closes++;
        Pending.OnError("disposed", "Client closed", null);
    }
}
