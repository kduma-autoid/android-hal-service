namespace KDuma.AutoId.Hal.Client;

// Each operation returns its own cancellation delegate. The Android SDK owns retries,
// token renewal, connection recovery and subscription restoration.
internal interface INativeClient : IDisposable
{
    Action Connect(HalCallback callback);
    Action RequestToken(string? permissionsJson, HalCallback callback);
    Action Authenticate(string token, HalCallback callback);
    Action Execute(string method, string? parametersJson, HalCallback callback);
    Action Subscribe(string pattern, HalCallback callback);
    Action ObserveConnection(HalCallback callback);
    Action ObserveAuth(HalCallback callback);
    Action ObserveProviders(HalCallback callback);
    void ClearToken();
    void Disconnect();
}

internal sealed partial class HalCallback(Action<string> success, Action<HalException> failure)
{
    public void OnSuccess(string json) => success(json);
    public void OnError(string code, string message, string? errorType) =>
        failure(HalException.FromNative(code, message, errorType));
}
