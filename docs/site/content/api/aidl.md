# AIDL

HAL Service wystawia kontrakt kliencki AIDL v2. SDK Android obsługuje wiązanie, sesję i odtwarzanie stanu. Dla własnej integracji źródłem deklaracji jest moduł `hal-client-contract`.

| Interfejs | Rola |
| --- | --- |
| `IHalService` | Udostępnia `getProtocolVersion()` i otwiera sesję przez `openSession(callback)`. |
| `IHalSession` | Przyjmuje polecenia, autoryzację, subskrypcje, anulowanie i zamknięcie. |
| `IHalCallback` | Dostarcza wyniki według identyfikatora żądania, zdarzenia i unieważnienie sesji. |

Wersja protokołu zwracana przez usługę to `2`. `HalPayload` przenosi JSON, w tym przez deskryptor pliku dla dużych danych. `HalResponse` opisuje wynik, błąd i metadane wykonawcy. Każda sesja ma własną autoryzację i subskrypcje. Kotlin i Java korzystają z `HalClient`, który zarządza tym cyklem.

[Pliki AIDL](https://github.com/kduma-autoid/android-hal-service/tree/v0.0.18/clients/android/hal-client-contract/src/main/aidl) · [Specyfikacja AIDL v2](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/protocol-aidl.md)
