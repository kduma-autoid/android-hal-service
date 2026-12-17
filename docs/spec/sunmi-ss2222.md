# Sunmi SS2222 USB

`sunmi.scanner.ss2222` obsługuje jeden skaner USB (`324F:0113`, w trybie danych `AF99:8001`) przez Android USB Host API
(minSdk 24). Moduł `plugins/sunmi/plugin-sunmi-scanner-ss2222-lib` dostarcza AAR;
HAL Sunmi i `plugin-sunmi-bundle` zawierają go w wariantach `stable` i `development`.
Części niezależne od SS2222 (parametry JSON, tabela AIM, opcje symbologii, składanie raportów HID, treść zdarzenia
`barcode`, typy błędów sterownika, cykl życia USB: zgody, hot-plug, zmiana tożsamości USB, zamykanie w tle) są w module
`plugins/common/usb-scanner-lib`, wspólnym dla skanerów USB.

Tryby USB skanera, protokół SSI, parametry i pomiary czasów opisuje osobna specyfikacja referencyjna
[`sunmi-ss2222-protocol.md`](sunmi-ss2222-protocol.md).

Provider `barcodeScanner` ma priorytet 110. Gotowy SS2222 wyprzedza `sunmi.scanner.inner`
(priorytet 100), z zachowaniem ustawień kolejności i włączenia providerów HAL.
`isSupported()` oznacza obsługę USB Host przez Androida. Dostępność jest zgłaszana dopiero
po otwarciu i inicjalizacji urządzenia. Odłączenie usuwa providera z dostępnych backendów.
Więcej niż jeden pasujący skaner oznacza błąd `ambiguous_device`, także gdy drugi pojawi się przy otwartym pierwszym
(ten jest wtedy oddawany).

## Połączenie i sesje

Sterownik sprawdza interfejs HID 1 oraz endpointy interrupt `82`/`02`, oba o rozmiarze 64 B.
Przejmuje tylko IF1 z `force=true`. IF0 pozostaje klawiaturą Androida. Zgoda USB jest wiązana
z urządzeniem i konkretną próbą połączenia; odmowa nie udostępnia skanera.

Inicjalizacja wyłącza skanowanie (`EA`), odczytuje wersję (`A3` → `A4`) i zapewnia tymczasowo
tryb `8A=11` oraz światło sterowane przez firmware (`F202=00`). Własny beep skanera po odczycie wyłącza (`38=00`),
jeśli pika HAL (niżej).
Skany spoza sesji są odrzucane. `trigger` uruchamia pojedynczą sesję bez limitu oczekiwania;
używa do tego sesji jednego kodu w skanerze (`8A=08`, `E9`, `E4`), odnawianej co 9 s (`E5`, `E4`), bo trwa
najwyżej 9,9 s. Samo `E9`/`EA` nie wystarcza: po ACK na `EA` skaner potrafi dokończyć złapany już kadr i piknąć
drugi raz. Pierwszy wynik zamyka przyjmowanie następnych i od razu powoduje jedno `EA`, po którym HAL przywraca
`8A=11` i `88`. W trybie klawiatury skaner
odpowie na nie dopiero po wypisaniu kodu (12,5 ms/znak), więc przez ten czas sesja jest w `STOPPING`.
`startContinuous` działa do
`stop`. Kolejny start aktywnej sesji zwraca `busy`, a `stop` w bezczynności jest idempotentny.
Odpowiedź sterująca wraca po potwierdzeniu komendy, wynik skanowania przychodzi zdarzeniem.

Komendy SSI są serializowane. Termin odpowiedzi wynosi 2 s, a w trybie klawiatury dodatkowo
20 ms na każdy bajt kodu, który skaner jeszcze wypisuje. Pierwsze `EA` po podłączeniu ma w trybie klawiatury
17 s, bo skaner mógł sam przeczytać i właśnie wypisywać kod, którego sterownik nie widział. Timeout unieważnia połączenie,
wysyła best-effort `EA` i wymaga fizycznego odłączenia oraz ponownego podłączenia skanera.
Spóźniony ACK nie jest odpowiedzią na następną komendę. Fragmentacja HID ma limit 16 KiB
oraz 1 s na wiadomość; niepełne i błędne wiadomości są odrzucane.
Puste transfery USB (0 B), obserwowane na Flex 3 pomiędzy poprawnymi raportami, nie są fragmentami
HID: są pomijane bez przerywania składania wiadomości.
Reconnect wraca do bezczynności; dalej decyduje ustawienie odczytu ciągłego (niżej).

## Beep z urządzenia (ustawienie)

Ustawienie pluginu **„Beep from the device's speaker”** (`deviceBeep`, domyślnie **włączone**): HAL odtwarza beep
z głośnika urządzenia (głośność multimediów) raz na każdy przyjęty kod, a skaner milczy. Beep nie jest komendą SSI,
więc nie czeka na wypisanie kodu w trybie klawiatury i nie opóźnia odczytu ciągłego. Dźwięk i klasa `Beeper` są w module
`plugins/common/scan-feedback-lib`, wspólnym z pluginem skanera wbudowanego.

- `isBeep`/`setBeep` dotyczą wtedy beepu HAL (do ponownej inicjalizacji pluginu); `38` zostaje `00`.
- Metoda `beep` gra z urządzenia: `ok` ten sam dźwięk, `error` oktawę niżej.
- `setParams` i `rawCommand` nadal piszą wprost do skanera.
- Przy zamknięciu i po błędzie HAL oddaje skaner z `38=01` (wartość fabryczna), także gdy zastał `00`: najpewniej zostawił
  je wcześniej zabity HAL. Skaner wyciszony na stałe będzie więc po zamknięciu HAL pikał do odłączenia zasilania.

## Tryb danych (ustawienie)

Fabrycznie skaner jest klawiaturą USB i każdy kod „pisze” w Androidzie, a kolejny kod czyta dopiero po
skończeniu pisania (ok. 12 ms na znak). Ustawienie pluginu **„Use data mode (no keyboard)”**
(`usbDataMode`, domyślnie **włączone**) przełącza skaner w tryb USB **TTDATA** (`F2 01=0C`, `AF99:8001`):
bez klawiatury, z SSI po bulk, z odczytem różnych kodów co ok. 160 ms zamiast 283–390 ms. Szczegóły
trybów: [`sunmi-ss2222-protocol.md`](sunmi-ss2222-protocol.md).

- Przy połączeniu w trybie klawiatury sterownik wyłącza skanowanie, sprawdza rewizję i wysyła `F2 01=0C`.
  Skaner znika z USB i wraca jako `AF99:8001`; w tym czasie stan to `CONNECTING`, nie `DISCONNECTED`.
  Inicjalizacja (parametry, `IDLE`) odbywa się już w trybie danych.
- Kontrolowane zamknięcie przywraca parametry, włącza skanowanie i **wysyła `F2 01=0E`**: skaner wraca
  w fabrycznym trybie klawiatury dla innych aplikacji. Po błędzie USB/SSI sterownik też wysyła `F2 01=0E`;
  ponowne wyliczenie urządzenia działa jak ponowne podłączenie, więc HAL sam łączy się znowu (bez odłączania kabla).
- Wyłączenie ustawienia przy otwartym skanerze przełącza go od razu na `0E`, włączenie – na `0C`.
- Jeśli HAL zostanie zabity bez zamknięcia, skaner zostaje w trybie danych (bez klawiatury) do ponownego
  startu HAL albo odłączenia zasilania.
- Android traktuje każdą tożsamość USB jako osobne urządzenie. W ustawieniach HAL nadaj dostęp także dla `AF99:8001`.
  Biblioteka rejestruje `Ss2222UsbAttachActivity` (bez interfejsu) z filtrem `USB_DEVICE_ATTACHED` dla obu
  tożsamości: wybór „Zawsze otwieraj” w systemowym oknie sprawia, że kolejne podłączenia i przełączenia
  dostają uprawnienie automatycznie.
- `getStatus.usbMode`: `"data"`, `"keyboard"` albo `null` (brak otwartego skanera).
- W trybie danych filtr klawiatury nie ma czego filtrować; reguła `UsbDevice(324F:0113)` zostaje dla trybu klawiatury.

## Odczyt ciągły (ustawienie)

Bez HAL skaner czyta kody cały czas. Sterownik HAL przejmuje go, wyłącza (`EA`) i włącza tylko na
żądanie. Tym zachowaniem steruje ustawienie pluginu **„Disable the scanner between scans"**
(`disableWhenIdle`, domyślnie **włączone**, na ekranie szczegółów pluginu w HAL):

- **włączone** (domyślnie): skaner jest wyłączony i czyta tylko w `trigger` / `startContinuous`;
- **wyłączone**: skaner czyta tak jak bez HAL, a HAL zgłasza każdy kod zdarzeniem
  `barcode` / `barcodeScanner.onScan`, bez wywoływania `trigger`.

Przy wyłączonym ustawieniu plugin sam uruchamia sesję ciągłą (`E9`), ilekroć skaner jest bezczynny
(`IDLE`): zaraz po inicjalizacji, po podłączeniu, po zakończeniu skanu (`trigger`, `stop`, auto-stop po
pojedynczym odczycie) i po wyłączeniu ustawienia. Po błędzie USB/SSI (timeout, NAK) sterownik oddaje
skaner włączony (`E9`) zamiast wyłączonego (`EA`), więc nie zostaje martwy do ponownego podłączenia.
Kontrolowane zamknięcie przywraca parametry i włącza skaner niezależnie od ustawienia. Inicjalizacja
nadal na chwilę wysyła `EA`, bo zapis parametrów wymaga bezczynności.

- Operacje wymagające bezczynności (`trigger`, `startContinuous`, `setSymbologies`, `setParams`,
  `rawCommand` `C6`/`E9`) najpierw zatrzymują sesję tła, a po nich odczyt ciągły wraca sam.
  Po `trigger` wraca dopiero po pojedynczym odczycie (lub `stop`).
- `stop` przy wyłączonym ustawieniu kończy bieżący skan, po czym odczyt ciągły wraca. Żeby skaner
  przestał czytać, włącz ustawienie.
- Włączenie ustawienia zatrzymuje tylko sesję uruchomioną przez plugin; sesja klienta trwa dalej.
- Nieudany start jest ponawiany z rosnącym odstępem (1 s … 30 s), nie przy każdym `IDLE`.
- `getStatus.continuous` mówi, czy skaner czyta ciągle (ustawienie wyłączone).

## Metody

Natywne nazwy mają prefiks `sunmi.scanner.ss2222.`. Wszystkie parametry są obiektami JSON.

| Metoda | Parametry | Wynik |
|---|---|---|
| `trigger` | `{}` | `{}` po ACK, potem jeden wynik |
| `stop` | `{}` | `{}` po ACK lub od razu w bezczynności |
| `startContinuous` | `{}` | `{}` po ACK, kolejne wyniki |
| `getStatus` | `{}` | `state`, `available`, `keyboardFilterEnabled`, `continuous`, `deviceBeep`, `usbMode`, `device` (jak `getDeviceInfo`); `usbMode` i `device` to `null` bez otwartego skanera |
| `getDeviceInfo` | `{}` | `model`, `productId`, `hardwareVersion`, `firmwareVersion` |
| `getSymbologies` | `{}` | `{"EAN13":true,…}`; nieznana wartość to `null` |
| `setSymbologies` | podzbiór poniższych kluczy | `{}` po kontrolnym odczycie; wszystkie albo żadna |
| `getSymbologyOptions` | `{}` | opcje poniżej; nieznana wartość to `null` |
| `setSymbologyOptions` | podzbiór, np. `{"UPC_A":{"preamble":"none"}}` | `{}` po kontrolnym odczycie; wszystkie albo żadna |
| `isBeep` | `{}` | `{"enabled":true}` |
| `setBeep` | `{"enabled":false}` | `{}` |
| `beep` | `{}`, `{"kind":"ok"}` lub `{"kind":"error"}` | `{}` po ACK (z urządzenia: od razu) |
| `readParam` | `{"id":138}` | `{"id":138,"value":"11"}` (hex) |
| `setParams` | `{"parameters":[{"id":3,"value":1}]}` | `{}` |
| `rawCommand` | `{"opcode":163,"data":""}` | `A3`: `{"reply":"60 A4 …"}` (hex), `C7`: jak `readParam`, pozostałe `{}` |

`barcodeScanner.trigger/stop` są odpowiednikami natywnych metod; `barcodeScanner.trigger` zwraca `{"status":"scanning"}`,
bo tak mówi kontrakt interfejsu. Diagnostyka
`readParam/setParams/rawCommand` istnieje tylko w `development`, wymaga włączonych metod
eksperymentalnych i uprawnienia `super`. Wywołanie AAR bezpośrednio omija autoryzację hosta;
aplikacja osadzająca bibliotekę odpowiada za kontrolę dostępu do jej API.

Przykład `setSymbologies`:

```json
{"DATA_MATRIX": true, "EAN13": true}
```

| Symbologia | Parametr SSI |
|---|---|
| `EAN13`, `EAN8` | `03`, `04` |
| `UPC_A`, `UPC_E` | `01`, `02` |
| `CODE128`, `GS1_128` | `08`, `0E` |
| `CODE39`, `ITF`, `CODABAR` | `00`, `06`, `07` |
| `QR_CODE`, `DATA_MATRIX` | `F025`, `F024` |
| `PDF417`, `CODE11`, `GS1_DATABAR` | `0F`, `0A`, `F052` |

Przełączniki przyjmują boolean. `DATA_MATRIX` dotyczy potwierdzonego kwadratowego Data Matrix.
Nie ma osobnego przełącznika MicroPDF417. 
Opcje symbologii (`getSymbologyOptions`, `setSymbologyOptions`), wartość fabryczna pierwsza:

| Symbologia | Opcja | Wartości | Parametr SSI |
|---|---|---|---|
| `EAN13` | `transmitCheckDigit` | `true`, `false` | `F2 16` |
| `EAN13` | `convertToIssn` | `false`, `true` | `F2 33` |
| `EAN13` | `addOn2`, `addOn5`, `requireAddOn` | `false`, `true` | `F2 3A`, `F2 3B`, `F2 3C` |
| `EAN8` | `transmitCheckDigit` | `true`, `false` | `F2 80` |
| `EAN8` | `addOn2`, `addOn5`, `requireAddOn` | `false`, `true` | `F2 37`, `F2 38`, `F2 39` |
| `UPC_A`, `UPC_E` | `preamble` | `system`, `none`, `country` | `22`, `23` |
| `UPC_A`, `UPC_E` | `transmitCheckDigit` | `true`, `false` | `28`, `29` |
| `UPC_E` | `convertToUpcA` | `false`, `true` | `25` |
| `CODE39` | `fullAscii`, `verifyCheckDigit`, `transmitCheckDigit` | `false`, `true` | `11`, `30`, `2B` |
| `ITF` | `verifyCheckDigit`, `transmitCheckDigit` | `false`, `true` | `31`, `2C` |
| `CODABAR` | `stripStartStop` | `false`, `true` | `37` |
| `CODE11` | `checkDigits` | `none`, `one`, `two` | `34` |
| `CODE11` | `transmitCheckDigit` | `false`, `true` | `2F` |

Dodatek EAN (2 lub 5 cyfr) jest dopisany zaraz za kodem, bez separatora, a `aimId` to wtedy `]E3`; kod bez dodatku nadal
się czyta, chyba że włączono `requireAddOn`. Bez `addOn2`/`addOn5` sam `requireAddOn` wyłącza odczyt. `convertToIssn` zamienia
EAN-13 z prefiksem 977 na 8-znakowy ISSN (`9770317847001` → `03178471`, dodatek przepada); inne EAN-13 się nie zmieniają.
`format` pozostaje `EAN13`/`EAN8`. Przy włączonym `convertToIssn` 8 cyfr z `]E0` to zawsze `EAN13` (nie `UPC_E`), a przy
`transmitCheckDigit: false` 12 cyfr z `]E0` to `EAN13` (nie `UPC_A`), o ile opcję ustawił HAL od podłączenia skanera.
Wyjątek: EAN-8 z dodatkiem innej długości niż włączona (np. 5 cyfr przy samym `addOn2`) skaner podaje jako `]E0`, więc
`format` to `UPC_E`; włącz oba dodatki.

Limitów długości nie ma celowo: zapis długości ITF blokuje go do odłączenia zasilania. Opcje UPC zmieniają długość
danych, po której rozróżniany jest `format`: z `]E0` 6–9 cyfr to UPC-E, 10–12 UPC-A, a 13 EAN-13 (także UPC-A z `country`,
czyli jego zapis EAN-13). Cyfra kontrolna sprawdzana, ale nie wysyłana, znika z danych. Sprawdzone na FLEX 3.

`isBeep`/`setBeep` bez beepu z urządzenia to `38` (0/1). Głośności skanera (`8C`) plugin nie zmienia.
Nieznane ustawienia i wartości są odrzucane przed wysłaniem USB. Nieznane wartości odczytane
z urządzenia mają w `getSymbologies` wartość `null`.

Zapisy są dozwolone w bezczynności, wyłącznie ze statusem SSI `00`. Sterownik zapamiętuje
poprzednie wartości, weryfikuje zapis i przy częściowym błędzie próbuje go wycofać.
Kontrolowane `dispose()` przywraca ustawienia sprzed przejęcia urządzenia i włącza skanowanie
dla innych aplikacji. Sprzątanie ma ograniczenie czasu. Po zabiciu procesu lub utracie USB
przywrócenie nie jest gwarantowane: ustawienia tymczasowe mogą pozostać do odłączenia zasilania.
`dispose()` czeka na to najwyżej 500 ms, bo działa na głównym wątku. Gdy skaner jeszcze wypisuje kod,
zamykanie kończy się w tle, a następny driver w tym samym procesie czeka z połączeniem. Jeśli proces zginie wcześniej,
skaner zostaje wyłączony do ponownego startu HAL lub podłączenia.

Diagnostyka czyta wyłącznie parametry z niepustą odpowiedzią w dostarczonym `sweep-all.tsv`.
`rawCommand` przyjmuje opcode jako liczbę i dane hex, bez nagłówka, statusu czy checksumy:

- `A3`: brak danych; zwraca `{"reply":"..."}` z pełną odpowiedzią SSI.
- `C7`: jeden identyfikator parametru, np. `"F2 02"`; wynik jak `readParam`.
- `C6`: `"FF <id> <value> ..."`; symbologie, ich opcje i `38`.
- `E6`: `"00"` lub `"01"`; jak `beep`.
- `E9`, `EA`: brak danych; jak `startContinuous` i `stop`.

Formatowanie, prefiksy/sufiksy, `EB`, `F303`, tryb USB i sterowanie światłem nie są zapisywalne
przez diagnostykę. Reset, zapis trwały i pozostałe komendy są odrzucane.

## Zdarzenia i TypeScript

Plugin emituje `sunmi.scanner.ss2222.barcode` oraz `barcodeScanner.onScan` z tym samym wynikiem:

```json
{"data":"123","format":"CODE128","rawData":"MTIz","aimId":"]C0"}
```

`rawData` to dokładna treść kodu w Base64, także binarna: bez identyfikatora AIM i bez jednego CR, który skaner dokleja
na końcu. `data` to te same bajty jako UTF-8; białe znaki z kodu pozostają. HAL wyłącza konwersję tekstu
na GBK w skanerze (`F206=00`, [`sunmi-ss2222-protocol.md`](sunmi-ss2222-protocol.md) §2.3), więc kod UTF-8 przychodzi bez strat.
Kod w innym kodowaniu trzeba odczytać z `rawData`.
`format` i `aimId` pochodzą z identyfikatora AIM (`2D=01`), który HAL włącza tylko w trybie danych: w trybie klawiatury
skaner wypisywałby go przed każdym kodem, więc `format` to tam `UNKNOWN`, a `aimId` nie ma. EAN-13, UPC-A i UPC-E mają wspólne
`]E0` i rozróżnia je długość. Składanie animowanych QR należy do klienta.

`sunmi.scanner.ss2222.stateChanged` zawiera `{"state":"IDLE"}`. Stany:
`DISCONNECTED`, `WAITING_FOR_PERMISSION`, `CONNECTING`, `IDLE`, `STARTING`, `SCANNING`,
`STOPPING`, `ERROR`. `sunmi.scanner.ss2222.error` zawiera `code` i `message`.

```ts
const scanner = await SunmiBarcodeScannerClient.forBackend(client, 'sunmi.scanner.ss2222');
const offScan = await scanner.onScan(scan => console.log(scan.data, scan.rawData));
const offState = await client.on('sunmi.scanner.ss2222.stateChanged@sunmi.scanner.ss2222',
  (_event, state) => console.log(state));
await scanner.trigger();
// Wynik przychodzi w onScan. Anulowanie sesji: await scanner.stop().
// Po zakończeniu pracy: await offScan(); await offState().
```

Przy włączonym ustawieniu odczytu ciągłego skaner czyta w tle sam, więc wystarczy `onScan`.
Bez niego po zdarzeniu `IDLE` można rozpocząć skanowanie ciągłe przez
`client.execute('sunmi.scanner.ss2222.startContinuous', {})` i zakończyć je przez `scanner.stop()`.
Metody natywne są też w istniejącym panelu metod HAL. Przy niedostępnym urządzeniu nowy HAL
ukrywa capability, więc jego metody nie są routowane. W aplikacji osadzającej AAR `getStatus`
można odczytać również przed połączeniem.

## Filtr klawiatury Androida

Plugin nie ma własnej usługi dostępności. Zgłasza HAL-owi regułę
`KeyboardFilterRule.UsbDevice(0x324F, 0x0113)` przez `getKeyboardFilterRules()`, a filtruje ją
wspólny filtr klawiatury HAL (`HalKeyboardFilterService`, zob. [`keyboard-filter.md`](keyboard-filter.md)).
Użytkownik włącza w ustawieniach dostępności jedną usługę „HAL keyboard filter"; panel pluginu
pokazuje regułę, stan filtra i przycisk przejścia do tych ustawień.
Filtr konsumuje DOWN/UP tylko z klawiatury o VID/PID SS2222, przez cały czas włączenia, również po
zakończeniu skanu. Inne klawiatury działają normalnie, a skanowanie przez USB działa także przy
wyłączonym filtrze.

`keyboardFilterEnabled` (`KeyboardFilter.isEnabled`) sprawdza globalne włączenie dostępności
i komponent filtra HAL w ustawieniach Androida. Nie dowodzi otrzymywania zdarzeń przez usługę:
Android/OEM lub inny filtr dostępności może wpływać na ich dostarczanie. Trzeba to sprawdzić na terminalu.

## AIDL i wdrożenie

`IPluginContext.setPluginAvailable(boolean)` dopisano na końcu kontraktu, zachowując numery
wcześniejszych transakcji. Nowy bundle ze starym hostem toleruje nieobsługiwaną transakcję:
komendy nadal sprawdzają sprzęt, ale stary host nie ukrywa dynamicznie odłączonego providera.
Zdarzenia i dostępność w nowym hostcie są powiązane z instancją i generacją inicjalizacji.
Wyparcie wersji wbudowanej przez bundle nie daje starym callbackom kontroli nad następcą.

## Odbiór na sprzęcie

Przy statusie `UNAVAILABLE` logcat z tagiem `SS2222` pokazuje przejścia stanów oraz kod i opis
błędu inicjalizacji, bez treści skanowanych kodów. `permission_denied` oznacza brak zgody Androida
na USB. Aby ponowić prośbę, wybierz **Ponów** przy skanerze w [ustawieniach HAL](device-permissions.md).
Wariant `development` dodatkowo loguje czas wysłania i zakończenia komend, metadane odpowiedzi SSI
oraz powód ich przyjęcia lub odrzucenia. Przy rozpoczęciu komendy i jej timeoutcie zapisuje stan
wątku USB, liczniki odczytów i wiek ostatniego raportu; porównanie pozwala odróżnić brak odbioru od
odrzucenia odpowiedzi. Logi nie zawierają treści kodów ani wartości parametrów.
`command_timeout` unieważnia połączenie i wymaga odłączenia oraz ponownego podłączenia skanera,
nawet jeśli urządzenie nadal figuruje na liście USB Androida.

Testy jednostkowe nie zastępują odbioru na Flex 3 z SS2222. Przeprowadzić osobno dla wersji
wbudowanej i bundle, w obu wariantach stabilności:

- Zgoda i odmowa USB; jeden i dwa skanery; odłączenie podczas komendy; reconnect do `IDLE`.
- Pojedynczy skan bez limitu, anulowanie, ciągły odczyt, długi QR i dokładne `rawData`.
- Konfiguracja, kontrolny odczyt, przywrócenie po zamknięciu i ponowna inicjalizacja pluginu.
- Chrome: pole tekstowe oraz przycisk z fokusem, opóźniony Enter po zakończeniu sesji.
- Natywne dialogi, zwykła klawiatura, filtr włączony i wyłączony, ewentualny drugi filtr dostępności.
- Domyślny i przypięty provider, wyparcie przez bundle i powrót do wersji wbudowanej.
- Diagnostyka z/bez `super`, z wyłączonymi metodami eksperymentalnymi oraz brak diagnostyki w `stable`.

Źródła protokołu: przekazane `HANDOFF.md`, `scanner-testapp/NOTES.md`, `sweep-all.tsv`
i logi sesji z archiwum `ss2222-handoff.zip` (rozpoznanie 2026-10-21).
