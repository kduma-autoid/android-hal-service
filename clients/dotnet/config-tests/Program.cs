using System.Text.Json;
using KDuma.AutoId.Hal.Build;

var fixture = JsonElement.Parse(File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "provider-manifest.json")));
var demo = new Plugin("plugin-generic-demo-lib", "demo.Alpha", "shared", "demo.alpha", "", "0");
foreach (var test in fixture.GetProperty("cases").EnumerateArray())
{
    // Mobile integrations do not expose the optional native-only build metadata.
    var entries = test.GetProperty("plugins").EnumerateArray().ToArray();
    if (entries.Any(e => e.TryGetProperty("build", out _))) continue;
    var plugins = entries.Select(e => demo with
    {
        PluginId = e.GetProperty("pluginId").GetString()!,
        Label = e.TryGetProperty("label", out var label) ? label.GetString()! : "",
        Version = e.TryGetProperty("version", out var version) ? version.ToString() : "0"
    }).ToArray();
    try
    {
        var services = Plugins.Services(plugins, test.GetProperty("baseIndent").GetString()!);
        if (!test.TryGetProperty("expectedXml", out var expected) || services != expected.GetString())
            throw new Exception($"Failed manifest case: {test.GetProperty("name")}");
    }
    catch (ArgumentException ex) when (test.TryGetProperty("expectedError", out var error) &&
                                       ex.Message.Contains(error.GetString()!)) { }
}

var other = demo with { PluginClass = "demo.Beta", Exposure = "private", PluginId = "" };
if (Plugins.Services([other, demo]) != Plugins.Services([demo]) ||
    Plugins.Coordinates([other], "1.0").Any(s => s.Contains("hal-client-provider")) ||
    !Plugins.Registry([other]).Contains("demo.Beta::new, PluginExposure.PRIVATE") ||
    Plugins.Coordinates([demo, other], "1.0").Count(s => s.Contains("plugin-generic-demo-lib")) != 1)
    throw new Exception("Unexpected embedded plugin registration.");
foreach (var bad in new[] { demo, other with { Version = "-1" }, other with { Exposure = "public" },
    other with { Artifact = "g:a:1:classifier" }, other with { PluginClass = "demo.Bad()" } })
{
    try { Plugins.Coordinates([demo, bad], "1.0"); }
    catch (ArgumentException) { continue; }
    throw new Exception("Accepted an invalid plugin.");
}
Console.WriteLine("HAL plugin configuration tests passed.");
