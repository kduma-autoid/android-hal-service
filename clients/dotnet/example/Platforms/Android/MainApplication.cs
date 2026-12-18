using Android.App;
using Android.Content.PM;
using Android.Runtime;
using KDuma.AutoId.Hal.Client;

namespace Example;

[Application]
public class MainApplication(IntPtr handle, JniHandleOwnership ownership) : MauiApplication(handle, ownership)
{
    protected override MauiApp CreateMauiApp()
    {
        var builder = MauiApp.CreateBuilder().UseMauiApp<App>();
        builder.Services.AddHalClient(options =>
        {
            options.ClientId = "hal-maui-example";
            options.RequestedPermissions = ["system", "demo"];
        });
        return builder.Build();
    }
}

[Activity(Theme = "@style/Maui.MainTheme.NoActionBar", MainLauncher = true,
    ConfigurationChanges = ConfigChanges.ScreenSize | ConfigChanges.Orientation |
        ConfigChanges.UiMode | ConfigChanges.ScreenLayout | ConfigChanges.SmallestScreenSize | ConfigChanges.Density)]
public class MainActivity : MauiAppCompatActivity { }
