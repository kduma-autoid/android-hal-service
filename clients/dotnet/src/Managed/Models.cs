using System.Text.Json;
using System.Text.Json.Serialization;

namespace KDuma.AutoId.Hal.Client;

[JsonConverter(typeof(JsonStringEnumConverter<HalMode>))]
public enum HalMode
{
    [JsonStringEnumMemberName("AUTO")] Auto,
    [JsonStringEnumMemberName("LOCAL_ONLY")] LocalOnly,
    [JsonStringEnumMemberName("REMOTE_ONLY")] RemoteOnly
}

public sealed class HalClientOptions
{
    public string ClientId { get; set; } = "";
    public string[] RequestedPermissions { get; set; } = [];
    public string? ServiceKey { get; set; }
    public string? Token { get; set; }
    public bool AutoRequestToken { get; set; }
    public HalMode Mode { get; set; }
    public string? ServicePackage { get; set; }
    public string? ServiceAction { get; set; }
    public Dictionary<string, string> LocalRoutes { get; } = new();
    public Dictionary<string, string> LocalRoutePrefixes { get; } = new();

    [JsonIgnore] public TimeSpan CommandTimeout { get; set; } = TimeSpan.FromSeconds(30);
    [JsonIgnore] public TimeSpan TokenRequestTimeout { get; set; } = TimeSpan.FromSeconds(75);
    [JsonIgnore] public TimeSpan MaxReconnectDelay { get; set; } = TimeSpan.FromSeconds(30);

    [JsonInclude] internal long CommandTimeoutMs => CommandTimeout.Ticks / TimeSpan.TicksPerMillisecond;
    [JsonInclude] internal long TokenRequestTimeoutMs => TokenRequestTimeout.Ticks / TimeSpan.TicksPerMillisecond;
    [JsonInclude] internal long MaxReconnectDelayMs => MaxReconnectDelay.Ticks / TimeSpan.TicksPerMillisecond;

    internal string ToNativeJson()
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(ClientId);
        ArgumentOutOfRangeException.ThrowIfNegativeOrZero(CommandTimeoutMs, nameof(CommandTimeout));
        ArgumentOutOfRangeException.ThrowIfNegativeOrZero(TokenRequestTimeoutMs, nameof(TokenRequestTimeout));
        ArgumentOutOfRangeException.ThrowIfNegativeOrZero(MaxReconnectDelayMs, nameof(MaxReconnectDelay));
        if (RequestedPermissions is null || RequestedPermissions.Any(string.IsNullOrWhiteSpace))
            throw new ArgumentException("Permission names must not be blank.", nameof(RequestedPermissions));
        if (Mode != HalMode.Auto && (LocalRoutes.Count != 0 || LocalRoutePrefixes.Count != 0))
            throw new ArgumentException("Local routes require Auto mode.", nameof(Mode));
        return JsonSerializer.Serialize(this, HalJson.Default.HalClientOptions);
    }
}

public sealed record HalResult(JsonElement Body, string? Provider, string? SourceId, bool ExecutedLocally);

public sealed record HalEvent(string Name, JsonElement Data, string? Source, string? SourceId, long? BuildVersionCode);

public sealed class HalToken
{
    public required string Token { get; init; }
    public required string[] Permissions { get; init; }

    [JsonInclude, JsonPropertyName("expiresAt")] internal long? ExpirationMs { get; init; }
    [JsonIgnore] public DateTimeOffset? ExpiresAt =>
        ExpirationMs is long ms ? DateTimeOffset.FromUnixTimeMilliseconds(ms) : null;
}

// Generated metadata keeps the SDK's own JSON contract usable in trimmed MAUI apps.
[JsonSourceGenerationOptions(PropertyNamingPolicy = JsonKnownNamingPolicy.CamelCase,
    DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull)]
[JsonSerializable(typeof(HalClientOptions))]
[JsonSerializable(typeof(HalResult))]
[JsonSerializable(typeof(HalToken))]
[JsonSerializable(typeof(HalEvent))]
[JsonSerializable(typeof(string[]))]
internal partial class HalJson : JsonSerializerContext;
