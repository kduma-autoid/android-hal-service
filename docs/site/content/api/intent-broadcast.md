# Intent i Broadcast

Po włączeniu właściwych transportów w HAL Service aplikacja Android może wykonywać pojedyncze komendy przez Intent i odbierać wybrane zdarzenia przez Broadcast.

- `dev.duma.hal.REQUEST_TOKEN` wymaga uruchomienia aktywności z wynikiem i przyjmuje `clientId` oraz opcjonalny `serviceKey`.
- `dev.duma.hal.EXECUTE` przyjmuje `token`, `method` i JSON w `params`. Dla wywołania oczekującego na wynik JSON odpowiedzi lub błędu znajduje się w extra `result`. Dla metod interfejsu extra `provider` identyfikuje wykonawcę.
- Broadcast używa akcji `dev.duma.hal.event.{eventName}` i pól `event`, `data` oraz opcjonalnego `source`. Jest publiczny i obejmuje zdarzenia zaznaczone przez operatora.

[Specyfikacja Intent](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/protocol-intent.md) · [Specyfikacja Broadcast](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/protocol-broadcast.md)
