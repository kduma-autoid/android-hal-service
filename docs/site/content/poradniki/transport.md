# Wybór transportu

| Scenariusz | Transport | Jak zacząć |
| --- | --- | --- |
| Aplikacja Android, także Expo i Capacitor | Binder / AIDL | Użyj fabryki SDK dla swojej platformy. |
| Przeglądarka z komendami i zdarzeniami | HTTP + WebSocket | Użyj `createWebHalClient`. Fabryki Expo i Capacitora wybierają tę kombinację na webie w 0.0.18. |
| Tylko komendy przez sieć | HTTP | Użyj `createHttpHalClient` albo [surowego HTTP](/api/http). |
| Jedno gniazdo dla komend i zdarzeń | WebSocket | Użyj `createWsHalClient` z importu `@kduma-autoid/hal-client/ws`. W 0.0.18 wywołaj `connect()` przed `requestToken()`. |
| Integracja Android przez mechanizmy systemowe | Intent / Broadcast | Użyj [kontraktów Intent i Broadcast](/api/intent-broadcast). |

W trybie HTTP + WebSocket oba kanały używają tego samego tokenu. `connectionState` opisuje gniazdo zdarzeń. Utrata gniazda nie blokuje komend przez działające HTTP.

Dla klienta przeglądarkowego sprawdź połączenie z hostem Androida i zgodność originu. Strona HTTPS powinna łączyć się zgodnie z polityką przeglądarki przez HTTPS i WSS.

[Przykłady konfiguracji TypeScript](/sdks/typescript)
