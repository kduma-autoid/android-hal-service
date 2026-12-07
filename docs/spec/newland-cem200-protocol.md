# Newland CEM200-SM: USB i protokół komend (specyfikacja referencyjna)

Ustalenia o skanerze **Newland Auto-ID NLS-CEM200-SM** (Sunmi sprzedaje go jako „CPad Price Checker”), podłączonym po USB
do Sunmi FLEX 3. Dokument dotyczy samego urządzenia; jak korzysta z niego HAL, opisuje [`newland-cem200.md`](newland-cem200.md).

**Źródła i pewność.** (1) Instrukcja „Scanner Settings.pdf” ze strony
[docs.sunmi.com](https://docs.sunmi.com/read/en-US/xzfmeghjk546) (rozdz. 7–12, numery stron drukowane), (2) próby z 1–2 grudnia
2026 (aplikacja-sonda), (3) deasemblacja `libScannerSdk.so` z `com.sunmi.scanner` 4.7.10. Oznaczenia: **✔** sprawdzone na
sprzęcie, **ⓘ** tylko z instrukcji, **?** nieznane.

Urządzenie: firmware `UJ101.YM.G04.1`, dekoder `7.2.13-em2x`, sprzęt `V1.c`, produkcja 2025-12-09 (`QRYSYS` ✔).

## 1. Tożsamości USB

`INTERF` wybiera interfejs i zapisuje go na stałe. Vendor `1EAB`.

| `INTERF` | PID | Nazwa | Interfejsy | Uwagi |
|---|---|---|---|---|
| **`3`** (fabrycznie) | `1D22` | `… USB POS KBW` | IF0 klawiatura HID (EP `81` IN, 8 B); IF1 HID POS (EP `82` IN, `03` OUT, 64 B) | ✔ |
| `5` | `1D10` | `… USB HID POS` | IF0 HID POS (EP `81` IN, `02` OUT, 64 B) | ✔ |
| `8` | `1D06` | CDC | – | ⓘ |
| `6` / `7` | `1D20` / `1D21` | IBM SurePOS | – | ⓘ |
| `0` | – | RS-232 | – | ⓘ; nie ustawiać po USB |

`INTERF^` odpowiada `0|3|5-8` ✔. Z HID-POS do klawiatury: `@INTERF3` ✔ (ACK, skaner wraca jako `1D22`).

**Zakładany tryb dla HAL: fabryczny `1D22`**, bez zmiany `INTERF` i bez skanowania kodów konfiguracyjnych.

## 2. Włączanie kanału komend w trybie klawiatury: raport funkcji `FE`

W `1D22` interfejs 1 jest zamknięty: raport `04` jest przyjmowany (64 B), ale bez odpowiedzi ✔. Otwiera go raport funkcji
`FE` (usage page `FF66`, 1 bajt), transfery kontrolne na **IF1**:

| Cel | Transfer | Wynik |
|---|---|---|
| odczyt | `A1 01`, wValue `03FE`, wIndex 1, 2 B | `FE 00` (domyślnie) ✔ |
| włączenie | `21 09`, wValue `03FE`, wIndex 1, dane `FE 01` | 2 B, odczyt `FE 01` ✔ |
| wyłączenie | to samo z `FE 00` | ✔ |

- `FE 01`: komendy odpowiadają, **kody przychodzą raportem `02`, klawiatura milknie** ✔.
- `FE 00`: klawiatura znów pisze, komendy są ignorowane ✔ (pierwszy kod po przełączeniu bywa ucięty w logu sondy).
- `FE` **przeżywa zamknięcie połączenia i zabicie aplikacji** ✔: po awarii hosta skaner nie pisze, aż ktoś wyśle `FE 00`
  albo skaner zostanie przepięty.
- **Przepięcie kasuje `FE` (wraca `00`) i wszystkie zapisy `#`** ✔ (`FE 01` z `#AIDENA1` przed, `FE 00` z `AIDENA0` po); skaner
  wraca jako `1D22` po ok. 4 s i od razu pisze jako klawiatura ✔. `com.sunmi.scanner` tylko odnotowuje urządzenie, nie przejmuje go ✔.
- `libScannerSdk.so` wysyła `FE 01`, czeka 50 ms, a przy zamykaniu `FE 00`. Biblioteka służy do aktualizacji firmware'u;
  tej ścieżki nie używać.

**Pułapka:** w sesji, w której raport `04` szedł także przez kontrolne `SET_REPORT` (`21 09`, `0204`), bez `FE 01`, następny
skan zawiesił skaner po jednym znaku i skaner zniknął z USB (przyczyna nieustalona). Zapis na EP `03` nie zawieszał ✔.

## 3. Raporty HID (64 B)

Deskryptor IF1 to kolekcja `8C:02` (Bar Code Scanner).

| Raport | Kierunek | Układ |
|---|---|---|
| `02` | IN | `[0]=02`, `[1]` długość 0–56, `[2..57]` dane, `[58..60]` AIM (deskryptor; w praktyce zera ✔), `[61..62]` puste, `[63]` bit 0 = „jest dalszy raport” |
| `04` | OUT | `[0]=04`, `[1]` długość 1–62, `[2..63]` komenda; reszta zera |

Kody i odpowiedzi przychodzą tym samym raportem `02`, odpowiedź zaczyna się `02 01 30 30 30 30`. Odpowiedź to **kilka osobnych
wiadomości**: prefiks (6 B, `[63]=0`), treść (po 56 B, `[63]=1` we wszystkich raportach poza ostatnim), `03` (1 B, `[63]=0`) ✔
(`QRYSYS`: 6, 56, 56, 56, 36, 1). Kod odczytany w trakcie komendy przyszedł po całej odpowiedzi, nie w jej środku ✔ (1 na 6 prób). Kod kończy CR ✔ (`TSUSET0D`). Kod 164-znakowy: 3 raporty
w ok. 15 ms ✔. UTF-8 przechodzi bez zmian ✔.

Biblioteka dzieli wychodzące komendy po 56 B z bajtem 63 = 1 (z deasemblacji, niesprawdzone); dłuższych niż 62 B nie próbowano.

## 4. Komendy

```
~ 01 "0000" <@|#> TAG SUBTAG [dane] [, SUBTAG [dane]] [; TAG …] ; 03
odpowiedź: 02 01 "0000" <echo z 06/15/05 przed każdym , ;> ; 03
```

`@` zapisuje na stałe (flash), `#` do odłączenia zasilania ✔ (przepięcie). `06` ACK, `15` NAK (zła
wartość), `05` ENQ (nieznany tag/podtag). Zapytania: `*` wartość, `&` fabryczna, `^` zakres; pusty podtag pyta o całą grupę
(`E13*`) ✔. Zapytania z `DEF`/`CUS` **nic nie wykonują**: zmieniona wartość przetrwała `E13*`, `E13&`, `E13^` ✔.

Odpowiedź zaczyna się ok. 3 ms po komendzie ✔. Pełny zrzut (tagi, wartości, zakresy, opisy z kodów konfiguracyjnych):
[`newland-cem200-params.tsv`](newland-cem200-params.tsv); wszystkie wartości były fabryczne.

**Zakazane w HAL:** `FACDEF`, `CUSDEF`, `CUSSAV`, `CUSDEL` oraz każde `@` (zapis do flash); `ALLENA`/`ALL1DC`/`ALL2DC` (włącza lub wyłącza
wszystko naraz, jak `F2 11` w SS2222).

### 4.1 Sterowanie (tymczasowe `#`)

| Komenda | Działanie |
|---|---|
| `SCNENA0` / `1` | wyłącza / włącza odczyt ✔ |
| `SCNMOD` | `0` Level, `2` Sense (fabr.), `3` Continuous, `4` Pulse, `7` Batch, `15` Advanced Sense (opisy z instrukcji; `0`, `2`, `3` ✔) |
| `SCNTRG1` / `0` | w trybie Level: rozpoczyna / kończy sesję odczytu ✔; nie ma ich w instrukcji |
| `01 54 04` / `01 50 04` (`SCNTCE1`) | komendy z instrukcji; **nie zadziałały** ✔ |
| `AIDENA1` | AIM przed kodem ✔ |
| `GRBENA`, `GRBVLL`, `GRBDUR`, `GRBFRQ` | beep po odczycie (`GRBENA0`: ACK ✔; czy wycisza, nie rozstrzygnięto) |
| `BEEPONxxxFyyyTnnV` | beep na żądanie, np. `BEEPON2000F250T20V`; ACK ✔, słychać ✔ |

Sesja Level (`SCNMOD0`) daje **jeden kod na `SCNTRG1`** ✔; potem skaner czeka na kolejne `SCNTRG1`. Limit sesji to `ORTSET`
(ms, fabrycznie `10000`): przy `3000` kod pokazany po 1,5 s został odczytany, po 4 s już nie ✔. **`ORTSET0` = bez limitu** (kod po
12 s odczytany) ✔. Drugie `SCNTRG1` w trakcie sesji **nie przedłuża jej** ✔. `SCNTRG0` kończy sesję ✔. **Świeżo zasilony skaner** (po wpięciu) ignoruje pierwsze `SCNTRG1`: brak odczytu aż do `SCNTRG0` i ponownego `SCNTRG1` ✔; po zabiciu pluginu ani po restarcie HAL-a tego nie ma. Dlatego HAL wysyła `SCNTRG0` na koniec przygotowania skanera.

Kody z ekranu (rolling QR, 8 klatek po 300 ms): w trybie **Sense** (`SCNMOD2`) skaner nie przeczytał w 8 s **nic**, w trybie
**Continuous** (`SCNMOD3`) w 10 s 56 odczytów, wszystkie klatki ✔. Powtórki tego samego kodu wstrzymuje reread timeout
(`RRDENA1`, `RRDDUR300` ms, `RRDREN1`: licznik odnawia się, dopóki kod jest w kadrze; wszystko fabrycznie).

### 4.2 Symbologie i opcje

AIM (`AIDENA1`): `]E0` EAN-13/UPC-A/UPC-E, `]E4` EAN-8 (także z dodatkiem), `]E3` EAN-13 z dodatkiem, `]C0` Code 128, `]Q1` QR,
`]A0` Code 39, `]I0` ITF, `]X0` ISSN i ISBN ✔.

| Opcja | Wynik |
|---|---|
| `E13CHK1`, `EA8CHK1` (`2` = wysyłaj) | bez cyfry kontrolnej ✔ |
| `E13AD21`, `E13AD51` + `E13REQ1` | dodatek 2-/5-cyfrowy, `]E3`, `590123412345712` / `590123412345752495` ✔ (2 z 2) |
| `EA8AD21`, `EA8AD51` + `EA8REQ1` | `]E4`, `9638507412` / `9638507452495` ✔ |
| dodatki **bez** `REQ1` | zawodne: w trybie Level przychodzi najczęściej sam kod (EAN-13 + 2 tylko raz na kilka prób) ✔ |
| `E13REQ1`/`EA8REQ1` | kod bez dodatku nie czyta się ✔ |
| `EA8EXP1` | EAN-8 → EAN-13: `96385074` → `0000096385074` (`]E0`) ✔ |
| `ISSENA` | **fabrycznie `1`**: `9770317847001` → `03178471` (`]X0`); `0` → EAN-13 ✔ |
| `UPEENA1` | UPC-E (fabrycznie wył.) ✔ |
| `UPAPRE`, `UPEPRE` | `0` bez, `1` znak systemu (fabr.), `2` kraj i system; `UPAPRE2`: `0012345678905`, `UPEPRE2`: `0001234565` ✔, `UPAPRE0` ✔ |
| `UPEEXP` | jest w instrukcji, firmware odpowiada `05` (ENQ) ✔ |
| `ISBENA`, `ISBT10` | fabrycznie ISBN-10: `9788372780638` → `8372780633` (`]X0`); **`979…` daje ISBN-10 bez sensu** (`1090636075`), jak w SS2222; `ISBT100` lub `ISBENA0` → zwykły `]E0` EAN-13 ✔ |

Fabrycznie włączone: m.in. EAN-13, EAN-8, UPC-A, ISBN, ISSN, Code 128, GS1-128, Code 39, ITF, QR, Code 93, AIM 128, DataBar; wyłączone: UPC-E, Data Matrix, PDF417, Aztec, Micro QR, Code 11, Codabar, ITF-14/ITF-6 (TSV).
Preferencje: kolumna „values” w TSV jest z OCR podpisów pod kodami i bywa zniekształcona; nazwy komend są odczytane z samych kodów.

## 5. Odczyt kodów z ekranu (do testów)

Skaner słabo czyta kody z ekranu laptopa. W ustawieniu z 2 grudnia: kod niżej na ekranie dawał 7 odczytów w 4 s (wyżej 0), szerokie
kody czytały się lepiej obrócone o 90°; wyniki się wahają.

## 6. Niepotwierdzone

- Czy `GRBENA0` wycisza beep po odczycie (słychać było piski różnej głośności, bez rozróżnienia okresów).
- Czy skaner kasuje `FE` przy zmianie `INTERF`.
- Czy filtr klawiatury jest potrzebny, gdy `FE 01` już wyciszyło klawiaturę, oraz kody w pierwszych ms po otwarciu.
- Komendy dłuższe niż 62 B; `SET_REPORT` raportu `04` (§2).
