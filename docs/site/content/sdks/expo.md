# Expo

`@kduma-autoid/hal-client-expo` wymaga Expo SDK 58 lub nowszego. Na Androidzie fabryka `createExpoHalClient` działa przez moduł natywny i Binder. W Expo Web korzysta z HTTP dla tokenu i komend oraz z WebSocket dla zdarzeń. iOS zwraca `not_supported`.

## Zbuduj aplikację Android

Po [instalacji pakietu](/start/instalacja) dodaj plugin do konfiguracji Expo. Jeśli masz już listę `plugins`, dopisz do niej wpis HAL.

```json
{
  "expo": {
    "plugins": ["@kduma-autoid/hal-client-expo"]
  }
}
```

```sh
npx expo prebuild --platform android
npx expo run:android
```

Użyj buildu deweloperskiego lub produkcyjnego zawierającego moduł natywny. W Expo Go na Androidzie fabryka zgłasza `native_module_missing`. Po zmianie konfiguracji pluginów ponów prebuild i zbuduj aplikację.

W kodzie współdzielonym `baseUrl` określa adres usługi dla web. Na Androidzie klient dociera do usługi przez Binder. [Pierwsza komenda](/start/komenda) pokazuje konfigurację obu platform.

[Przykład Expo](/przyklady/expo) · [Konfiguracja pluginów osadzonych](/poradniki/pluginy-osadzone)
