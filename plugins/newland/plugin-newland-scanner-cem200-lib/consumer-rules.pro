# HAL discovers built-in providers by class name and their Context constructor.
-keep class dev.duma.android.hal.plugins.newland.cem200.NewlandCem200ScannerPlugin {
    public <init>(android.content.Context);
}
