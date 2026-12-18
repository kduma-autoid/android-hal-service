using System.Globalization;
using System.Security;
using System.Text;
using System.Text.RegularExpressions;

namespace KDuma.AutoId.Hal.Build;

internal sealed record Plugin(string Artifact, string PluginClass, string Exposure, string PluginId, string Label, string Version);

internal static class Plugins
{
    const string Group = "dev.duma.android.hal";

    public static string[] Coordinates(Plugin[] plugins, string sdk)
    {
        var result = new List<string> { $"{Group}:hal-client-bridge:{sdk}", $"{Group}:hal-client-embedded:{sdk}" };
        var classes = new HashSet<string>();
        if (plugins.Any(p => p.Exposure == "shared")) result.Add($"{Group}:hal-client-provider:{sdk}");
        foreach (var p in plugins)
        {
            if (!Regex.IsMatch(p.PluginClass, @"\A[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)+\z") ||
                !classes.Add(p.PluginClass))
                throw new ArgumentException($"{p.Artifact}: expected a unique, fully qualified PluginClass.");
            if (p.Exposure is not ("private" or "shared"))
                throw new ArgumentException($"{p.Artifact}: Exposure must be private or shared.");
            if (!int.TryParse(p.Version, NumberStyles.None, CultureInfo.InvariantCulture, out _) ||
                Regex.IsMatch(p.Label + p.PluginId, @"[\x00-\x1f\x7f]"))
                throw new ArgumentException($"{p.Artifact}: expected a nonnegative Version and text without control characters.");
            if (Regex.IsMatch(p.Artifact, @"\A[A-Za-z0-9][A-Za-z0-9._-]*\z"))
                result.Add($"{Group}:{p.Artifact}:{sdk}");
            else if (Regex.IsMatch(p.Artifact, @"\A[A-Za-z0-9][A-Za-z0-9._+-]*(:[A-Za-z0-9][A-Za-z0-9._+-]*){2}\z"))
                result.Add(p.Artifact);
            else throw new ArgumentException($"{p.Artifact}: expected an artifact name or group:name:version.");
        }
        return result.Distinct().ToArray();
    }

    public static string Registry(Plugin[] plugins)
    {
        var registrations = plugins.Select(p =>
            $"            .register({p.PluginClass}::new, PluginExposure.{p.Exposure.ToUpperInvariant()})");
        return $$"""
            package dev.duma.android.hal.generated;

            import android.app.Application;
            import dev.duma.android.hal.client.embedded.*;

            public final class HalGeneratedPlugins {
                public static void install(Application application) {
                    HalEmbeddedPlugins.install(application, EmbeddedPluginsConfig.builder()
            {{string.Join("\n", registrations)}}
                        .build());
                }
            }
            """;
    }

    // Match the provider-manifest.json contract, including aapt2's literal prefix escaping.
    public static string Services(Plugin[] plugins, string indent = "        ")
    {
        var ids = new HashSet<string>();
        var output = new StringBuilder();
        foreach (var p in plugins.Where(p => p.Exposure == "shared"))
        {
            var slot = ids.Count;
            if (slot >= 16) throw new ArgumentException("At most 16 plugins can be shared.");
            if (string.IsNullOrWhiteSpace(p.PluginId)) throw new ArgumentException("pluginId must not be blank");
            if (!ids.Add(p.PluginId)) throw new ArgumentException($"Plugin '{p.PluginId}' is declared twice");

            void Line(string value) => output.Append(indent).Append(value).Append('\n');
            void Meta(string name, string value)
            {
                var literal = value.Replace("\\", "\\\\");
                if ("@?#".Contains(literal[0])) literal = "\\" + literal;
                Line($"    <meta-data android:name=\"plugin.{name}\" android:value=\"{SecurityElement.Escape(literal)}\" />");
            }
            Line("<service");
            Line($"    android:name=\"dev.duma.android.hal.client.provider.HalPluginSlot{slot}\"");
            Line("    android:exported=\"true\">");
            Line("    <intent-filter>");
            Line("        <action android:name=\"dev.duma.android.hal.HARDWARE_PLUGIN\" />");
            Line("    </intent-filter>");
            Meta("id", p.PluginId);
            Meta("source", "app_embedded");
            Meta("version", p.Version);
            if (!string.IsNullOrWhiteSpace(p.Label)) Meta("label", p.Label);
            Line("</service>");
        }
        return output.ToString();
    }
}
