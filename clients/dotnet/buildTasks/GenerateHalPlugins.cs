using Microsoft.Build.Framework;

// Records in the netstandard2.0 MSBuild task.
namespace System.Runtime.CompilerServices { internal static class IsExternalInit { } }

namespace KDuma.AutoId.Hal.Build
{
    public sealed class GenerateHalPlugins : Microsoft.Build.Utilities.Task
    {
        [Required] public ITaskItem[] Items { get; set; } = [];
        [Required] public string OutputDir { get; set; } = "";
        [Required] public string SdkVersion { get; set; } = "";
        [Required] public string Repository { get; set; } = "";

        public override bool Execute()
        {
            try
            {
                var plugins = Items.Select(item => new Plugin(item.ItemSpec, item.GetMetadata("PluginClass"),
                    item.GetMetadata("Exposure"), item.GetMetadata("PluginId"), item.GetMetadata("Label"),
                    item.GetMetadata("Version"))).ToArray();
                var artifacts = Plugins.Coordinates(plugins, SdkVersion);
                var services = Plugins.Services(plugins);
                if (!Uri.TryCreate(Repository, UriKind.Absolute, out var uri) ||
                    (uri.Scheme != "https" && !uri.IsFile) || uri.UserInfo.Length != 0)
                    throw new ArgumentException("HalMavenUrl must be an HTTPS or file URL without credentials.");

                Directory.CreateDirectory(OutputDir);
                void Write(string name, string value)
                {
                    var path = Path.Combine(OutputDir, name);
                    if (!File.Exists(path) || File.ReadAllText(path) != value) File.WriteAllText(path, value);
                }
                Write("HalGeneratedPlugins.java", Plugins.Registry(plugins));
                Write("AndroidManifest.xml",
                    "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">\n" +
                    "    <application>\n" + services + "    </application>\n</manifest>\n");
                Write("dependencies.txt", uri.AbsoluteUri + "\n" + string.Join("\n", artifacts));
                return true;
            }
            catch (ArgumentException error)
            {
                Log.LogError("HalEmbeddedPlugin: {0}", error.Message);
                return false;
            }
        }
    }
}
