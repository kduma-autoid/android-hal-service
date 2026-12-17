using System.Diagnostics.CodeAnalysis;
using System.Text.Json;

namespace KDuma.AutoId.Hal.Client;

/// <summary>A reusable HAL session. Native callbacks are delivered on the Android main thread.</summary>
public sealed class HalClient : IDisposable
{
    private readonly INativeClient native;
    private int disposed;

    internal HalClient(INativeClient native) => this.native = native;

#if ANDROID
    public HalClient(HalClientOptions options)
        : this(new AndroidClient(options.ToNativeJson())) { }
#endif

    public Task ConnectAsync(CancellationToken cancellationToken = default) =>
        RunAsync(native.Connect, cancellationToken);

    public Task<HalToken> RequestTokenAsync(CancellationToken cancellationToken = default) =>
        RequestTokenCoreAsync(null, cancellationToken);

    public Task<HalToken> RequestTokenAsync(string[] permissions, CancellationToken cancellationToken = default)
    {
        // An empty array in the wire protocol would expand this request to all permissions.
        if (permissions is not { Length: > 0 } || permissions.Any(string.IsNullOrWhiteSpace))
            throw new ArgumentException("Specify at least one non-blank permission.", nameof(permissions));
        return RequestTokenCoreAsync(JsonSerializer.Serialize(permissions, HalJson.Default.StringArray), cancellationToken);
    }

    private async Task<HalToken> RequestTokenCoreAsync(string? permissions, CancellationToken cancellationToken)
    {
        var json = await RunAsync(cb => native.RequestToken(permissions, cb), cancellationToken).ConfigureAwait(false);
        return JsonSerializer.Deserialize(json, HalJson.Default.HalToken)!;
    }

    public Task AuthenticateAsync(string token, CancellationToken cancellationToken = default)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(token);
        return RunAsync(cb => native.Authenticate(token, cb), cancellationToken);
    }

    public void ClearToken()
    {
        ThrowIfDisposed();
        native.ClearToken();
    }

    public void Disconnect()
    {
        ThrowIfDisposed();
        native.Disconnect();
    }

    public Task<HalResult> GetDescribeAsync(CancellationToken cancellationToken = default) =>
        ExecuteAsync("system.describe", cancellationToken: cancellationToken);

    public Task<HalResult> GetStatusAsync(CancellationToken cancellationToken = default) =>
        ExecuteAsync("system.status", cancellationToken: cancellationToken);

    public Task<HalResult> ExecuteAsync(string method, CancellationToken cancellationToken) =>
        ExecuteAsync(method, default(JsonElement), cancellationToken);

    /// <summary>Execute a command with optional JSON parameters. Works in trimmed and AOT applications.</summary>
    public async Task<HalResult> ExecuteAsync(string method, JsonElement parameters = default,
        CancellationToken cancellationToken = default)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(method);
        string? body = parameters.ValueKind == JsonValueKind.Undefined ? null : parameters.GetRawText();
        var json = await RunAsync(cb => native.Execute(method, body, cb), cancellationToken).ConfigureAwait(false);
        return JsonSerializer.Deserialize(json, HalJson.Default.HalResult)!;
    }

    [RequiresUnreferencedCode("Use the JsonElement overload in trimmed apps.")]
    [RequiresDynamicCode("Use the JsonElement overload in AOT apps.")]
    public Task<HalResult> ExecuteAsync(string method, object parameters, CancellationToken cancellationToken = default) =>
        ExecuteAsync(method, JsonSerializer.SerializeToElement(parameters), cancellationToken);

    /// <summary>Disposing the returned subscription stops delivery. A terminal error also ends the subscription.</summary>
    public IDisposable Subscribe(string pattern, Action<HalEvent> listener, Action<HalException>? onError = null)
    {
        ThrowIfDisposed();
        ArgumentException.ThrowIfNullOrWhiteSpace(pattern);
        ArgumentNullException.ThrowIfNull(listener);
        return new Subscription(native.Subscribe(pattern, new HalCallback(
            json => listener(JsonSerializer.Deserialize(json, HalJson.Default.HalEvent)!),
            error => onError?.Invoke(error))));
    }

    public IDisposable OnConnectionStateChanged(Action<string> listener) => Observe(native.ObserveConnection, listener);
    public IDisposable OnAuthStateChanged(Action<string> listener) => Observe(native.ObserveAuth, listener);
    public IDisposable OnProviderChanged(Action<string> listener) => Observe(native.ObserveProviders, listener);

    private IDisposable Observe(Func<HalCallback, Action> subscribe, Action<string> listener)
    {
        ThrowIfDisposed();
        ArgumentNullException.ThrowIfNull(listener);
        return new Subscription(subscribe(new HalCallback(
            json => listener(JsonElement.Parse(json).GetString()!), _ => { })));
    }

    private async Task<string> RunAsync(Func<HalCallback, Action> start, CancellationToken token)
    {
        ThrowIfDisposed();
        token.ThrowIfCancellationRequested();
        var completion = new TaskCompletionSource<string>(TaskCreationOptions.RunContinuationsAsynchronously);
        var cancel = start(new HalCallback(
            json => completion.TrySetResult(json),
            error => completion.TrySetException(error)));

        // Native cancellation suppresses both callbacks. Win the race with completion before
        // sending cancellation, including when cancellation happened while start was running.
        using var registration = token.Register(() =>
        {
            if (completion.TrySetCanceled(token)) cancel();
        });
        return await completion.Task.ConfigureAwait(false);
    }

    private void ThrowIfDisposed() => ObjectDisposedException.ThrowIf(Volatile.Read(ref disposed) != 0, this);

    public void Dispose()
    {
        if (Interlocked.Exchange(ref disposed, 1) == 0) native.Dispose();
    }

    private sealed class Subscription(Action cancel) : IDisposable
    {
        private Action? unsubscribe = cancel;
        public void Dispose() => Interlocked.Exchange(ref unsubscribe, null)?.Invoke();
    }
}
