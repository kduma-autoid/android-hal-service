# Android Kotlin

Dodaj artefakt Maven `dev.duma.android.hal:hal-client:0.0.18` zgodnie z [instrukcją instalacji](/start/instalacja). SDK używa Binder i protokołu [AIDL v2](/api/aidl). Biblioteka dodaje deklarację widoczności pakietu HAL Service w manifeście.

Utwórz klienta przez `HalClient.builder(context)`. Domyślny `HalMode.AUTO` wybiera połączenie z HAL Service oraz obsługuje pluginy osadzone, jeśli aplikacja zainstalowała ich hosta. Połączenie jest leniwe, a `connect()` umożliwia jego wcześniejsze otwarcie.

| Operacja | Metoda |
| --- | --- |
| Uzyskanie tokenu | `suspend fun requestToken()` |
| Polecenie | `execute(method, paramsJson)` albo `execute(method, params: JsonElement)` |
| Nasłuch | `events(pattern): Flow<HalEvent>` |
| Katalog i status | `getDescribe()` i `getStatus()` |
| Zakończenie | `close()` zwalnia klienta i jego subskrypcje |

Metody zawieszające uruchamiaj w korutynach powiązanych z cyklem życia właściciela klienta. `HalResult.body` zawiera tekst JSON lub `null`. Przy operacjach interfejsu `provider` wskazuje plugin, a `executedLocally` informuje, czy wykonał je osadzony host.

[Przykład Kotlin](/przyklady/kotlin) · [Referencja Kotlin / Java](/api/android)
