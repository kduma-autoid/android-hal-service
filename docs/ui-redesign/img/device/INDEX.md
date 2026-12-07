# Real device screenshots — Sunmi FLEX 3 (Android 13, 1920x1080, density 204 → ~1506x847dp landscape, dark theme)
App: dev.duma.android.hal.service 0.0.13 (16), sunmi development flavour, real plugins/data. Taken 2026-11-30 via adb.

- 00-launch.png — Dashboard (running), dev server block. Dark toolbar is light purple w/ white title; Start/Stop both enabled; Sunmi taskbar overlaps bottom.
- 01-drawer.png — navigation drawer open (7 sections + Open Web Demo).
- 02-transports.png — Transports.
- 03-broadcasts.png — Broadcasts (long event checkbox list).
- 04-plugins.png, 04b-plugins-scrolled.png — Plugins list (real Sunmi plugins; e.g. Sunmi: Printer has 25 methods, 15 events).
- 05-interfaces.png — Interfaces list (barcodeScanner 4/4, light 1/2, magneticCardReader 1/2, printer 1/1, scale 0/1).
- 06-tokens.png — Tokens (2 web tokens with "*"; "Swipe to revoke").
- 07-security.png (07b identical, nothing to scroll) — Security, permissions granted, both switches off.
- 10-plugin-detail-printer*.png — Plugin detail Sunmi: Printer (top, scrolled, scrolled more) — very long API doc.
- 11-interface-detail-barcodescanner*.png — Interface detail barcodeScanner (top; implementors with ↑/↓ + switches, DEFAULT in blue).
- 12-notification-hal-crop.png — foreground notification in the system shade (cropped; generic wrench icon from system, no actions). Full shade not kept (personal data).
- 13-grant-dialog-overlay.png — overlay grant dialog over the app: LIGHT framework dialog over dark app, teal buttons in a row "ALLOW FOR TODAY … DENY (57) ALLOW PERMANENTLY" (on phone they stack vertically). Request without requestedPermissions → "all (*)".
- 14-plugin-detail-settings.png, 14b-plugin-detail-settings-scrolled.png — Plugin detail "Sunmi: SS2222 USB Scanner" (sunmi.scanner.ss2222): keyboard filter panel (rule USB 324F:0113, enabled) + EXPERIMENTAL PLUGIN opt-in checkbox + Settings with 2 checkboxes with long descriptions ("Disable the scanner between scans", "Use data mode (no keyboard)") + API 11 methods / 3 events in groups (Scanning, Configuration…). The "kitchen-sink" plugin detail case — real, requested by owner.
