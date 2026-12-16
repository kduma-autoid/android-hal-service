# HAL discovers built-in providers by class name and their Context constructor.
-keep class dev.duma.android.hal.plugins.newland.ns021.NewlandNs021ScannerPlugin {
    public <init>(android.content.Context);
}
