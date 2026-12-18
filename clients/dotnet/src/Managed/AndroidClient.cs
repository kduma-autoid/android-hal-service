#if ANDROID
using Microsoft.Extensions.DependencyInjection;

namespace KDuma.AutoId.Hal.Client;

public static class HalServiceCollectionExtensions
{
    public static IServiceCollection AddHalClient(this IServiceCollection services, Action<HalClientOptions> configure)
    {
        ArgumentNullException.ThrowIfNull(configure);
        var options = new HalClientOptions();
        configure(options);
        return services.AddSingleton(_ => new HalClient(options));
    }
}

internal sealed partial class HalCallback : Java.Lang.Object, Native.IDotnetCallback;

internal sealed class AndroidClient(string optionsJson) : INativeClient
{
    private readonly Native.DotnetHalClient client = new(Android.App.Application.Context, optionsJson);

    public Action Connect(HalCallback callback) => client.Connect(callback).Cancel;
    public Action RequestToken(string? permissionsJson, HalCallback callback) =>
        client.RequestToken(permissionsJson, callback).Cancel;
    public Action Authenticate(string token, HalCallback callback) => client.Authenticate(token, callback).Cancel;
    public Action Execute(string method, string? parametersJson, HalCallback callback) =>
        client.Execute(method, parametersJson, callback).Cancel;
    public Action Subscribe(string pattern, HalCallback callback) => client.Subscribe(pattern, callback).Cancel;
    public Action ObserveConnection(HalCallback callback) => client.ObserveConnection(callback).Cancel;
    public Action ObserveAuth(HalCallback callback) => client.ObserveAuth(callback).Cancel;
    public Action ObserveProviders(HalCallback callback) => client.ObserveProviders(callback).Cancel;
    public void ClearToken() => client.ClearToken();
    public void Disconnect() => client.Disconnect();
    public void Dispose() => client.Close();
}
#endif
