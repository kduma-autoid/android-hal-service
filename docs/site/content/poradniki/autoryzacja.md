# Autoryzacja

Token sesji służy do dostępu do usługi HAL. Pluginy osadzone wykonywane lokalnie działają z uprawnieniami aplikacji Android i nie wymagają tokenu HAL.

## Zgoda użytkownika

Ustaw stały `clientId`, poproś o potrzebne uprawnienia i wywołaj `requestToken()`. Urządzenie może pokazać dialog. Gdy HAL odmówi lub przekroczy limit oczekiwania, pokaż ten stan i pozwól operatorowi ponowić prośbę.

Surowe protokoły przyjmują `requestedPermissions` jako niepustą listę niepustych napisów. Pominięcie pola pozwala uzyskać zakres, jaki przyzna operator lub klucz. Sprawdź faktycznie przyznane `permissions` w odpowiedzi.

## Klucz serwisowy

Podpisany JWT przekazany jako `serviceKey` pozwala uzyskać token bez dialogu. Dopasuj uprawnienia i ograniczenia klucza do klienta. Klucz ograniczony do pakietu lub certyfikatu wymaga klienta z rozpoznaną tożsamością Androida, a klucz z `origins` wymaga zgodnego nagłówka `Origin`.

Dla HTTP wysyłaj token jako `Authorization: Bearer <token>`. W surowym WebSocket i AIDL przekaż go przez `authenticate` dla danej sesji. SDK wykonują te kroki przez warstwę transportu.

## Wygaśnięcie i odwołanie

`unauthorized` wskazuje odrzucony token, `forbidden` oznacza brak uprawnienia do operacji. SDK może odnowić token z kluczem serwisowym lub z `autoRequestToken` i raz ponowić żądanie odrzucone przed dotarciem do pluginu. Bez automatycznego odnowienia reaguj na stan `expired` i pozwól ponownie pobrać token.

[Specyfikacja autoryzacji](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/auth.md) · [Kody błędów](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/error-codes.md)
