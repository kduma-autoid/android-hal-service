namespace KDuma.AutoId.Hal.Client;

public class HalException(string code, string message, string? errorType = null) : Exception(message)
{
    public string Code { get; } = code;
    public string? ErrorType { get; } = errorType;

    internal static HalException FromNative(string code, string message, string? errorType) => code switch
    {
        "unauthorized" => new HalUnauthorizedException(message),
        "forbidden" => new HalForbiddenException(message),
        "timeout" => new HalTimeoutException(message),
        "hal_not_installed" or "service_unavailable" or "protocol_mismatch" or "background_start_restricted"
            => new HalConnectionException(code, message),
        _ => new HalException(code, message, errorType)
    };
}

public sealed class HalUnauthorizedException(string message) : HalException("unauthorized", message);
public sealed class HalForbiddenException(string message) : HalException("forbidden", message);
public sealed class HalTimeoutException(string message) : HalException("timeout", message);
public sealed class HalConnectionException(string code, string message) : HalException(code, message);
