# Pozostałe urządzenia

Katalog konkretnego urządzenia zależy od zainstalowanych pluginów, czynnych providerów i uprawnień klienta. Odczytaj `system.describe` przed wyświetleniem dostępnych funkcji w aplikacji.

| Kategoria | Gdzie zacząć |
| --- | --- |
| RFID | Sprawdź dostępność `sunmi.rfid` i zdarzenia publikowane przez ten plugin. |
| Czytniki kart magnetycznych | Sprawdź interfejs `magneticCardReader` oraz provider MSR605x, jeśli jest zainstalowany. |
| Lampki sygnalizacyjne | Sprawdź interfejs `light` i cechy wybranego providera, np. `sunmi.tms.led`. |
| Ekran i stacja dokująca | Sprawdź odpowiednio pluginy `sunmi.screen` i `sunmi.docker` w katalogu urządzenia Sunmi. |

[Przegląd integracji sprzętowych](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/hardware-integration.md)
