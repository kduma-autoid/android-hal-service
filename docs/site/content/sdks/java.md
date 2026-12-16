# Android Java

Użyj tego samego artefaktu Maven `dev.duma.android.hal:hal-client:0.0.18` co w Kotlinie. [Zobacz konfigurację repozytorium Maven](/start/instalacja).

Java korzysta z `HalClient.builder(context)` oraz metod callbackowych, np. `requestTokenAsync`, `executeAsync` i `getDescribeAsync`. Callbacki są domyślnie dostarczane na wątek główny. W razie potrzeby ustaw własny `callbackExecutor` w builderze.

`executeAsync` zwraca `Cancellable`. Wywołanie `cancel()` przed zakończeniem zapobiega dostarczeniu callbacku operacji. Rezultat odczytaj przez `getBody()`, a metadane przez `getProvider()` i `getExecutedLocally()`. `on(pattern, listener, onError)` zwraca `Subscription`, którą zamkniesz przez `close()`. Na końcu zamknij także klienta.

[Przykład Java](/przyklady/java) · [Referencja Kotlin / Java](/api/android)
