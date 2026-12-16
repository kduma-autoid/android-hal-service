# Tryb hybrydowy

W Android SDK tryb określa, skąd klient może wykonywać komendy i odbierać zdarzenia.

| Tryb | Dostępne trasy |
| --- | --- |
| `HalMode.AUTO` | Lokalne i zdalne. Jeśli host pluginów jest dostępny, klient pracuje hybrydowo. |
| `HalMode.REMOTE_ONLY` | Komendy i zdarzenia z HAL Service. |
| `HalMode.LOCAL_ONLY` | Pluginy osadzone. Wymaga zainstalowanego hosta. |

Dla trybu `AUTO` `localRoute(method, pluginId)` lub `localRoutePrefix(prefix, pluginId)` pozwalają wyznaczyć trasę prywatną przed zbudowaniem klienta. Operacje wykonane lokalnie nie wymagają tokenu usługi.

`getDescribe()` pokazuje katalog scalony, gdy dostępne są obie strony. Gdy klient ma dostęp wyłącznie lokalny, odpowiedź opisuje tryb `offline` i może zawierać `remoteError`. Przez most Expo i Capacitora `getDescribe()` również korzysta z tego katalogu. W Kotlinie surowe `execute("system.describe")` jest wywołaniem do usługi.

Dla urządzenia, z którego korzysta kilka procesów, udostępnij plugin przez `SHARED` i pozwól HAL koordynować własność. [Model routingu i własności](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/android-client-sdk.md#routing-hybrydowy)
