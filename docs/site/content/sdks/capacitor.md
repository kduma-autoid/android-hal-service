# Capacitor

`@kduma-autoid/hal-client-capacitor` współpracuje z Capacitor 9. Android wymaga API 26 lub nowszego i Javy 21. Fabryka `createCapacitorHalClient` korzysta z natywnego pluginu na Androidzie i z HTTP + WebSocket w przeglądarce. iOS zwraca `not_supported`.

## Zsynchronizuj projekt Android

Po [instalacji pakietu](/start/instalacja) dodaj skrypt do istniejącej sekcji `scripts` w `package.json`. Hook dopisuje repozytorium Maven i zależności Androida oraz generuje konfigurację pluginów osadzonych, jeśli ich używasz.

```json
{
  "scripts": {
    "capacitor:sync:after": "hal-capacitor-sync"
  }
}
```

Dodaj platformę przez `npx cap add android`, jeśli projekt jeszcze jej nie zawiera. Po zbudowaniu aplikacji webowej do katalogu `webDir` wykonaj:

```sh
npx cap sync android
npx cap open android
```

W kodzie korzystaj z fabryki `createCapacitorHalClient`, która wybiera implementację dla platformy. `baseUrl` służy wersji webowej. W aplikacji Android wywołania trafiają przez most natywny.

[Przykład Capacitora](/przyklady/capacitor) · [Konfiguracja pluginów osadzonych](/poradniki/pluginy-osadzone)
