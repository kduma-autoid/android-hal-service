# Newland NS021: USB i protokół komend (specyfikacja referencyjna)

Ustalenia o ręcznym skanerze **Newland NS021** (Sunmi, firmware Newland), podłączonym po USB do Sunmi FLEX 3. Dokument
dotyczy samego urządzenia; jak korzysta z niego HAL, opisuje [`newland-ns021.md`](newland-ns021.md). Składnia komend jest
ta sama co w CEM200, więc opisane tu są tylko różnice wobec [`newland-cem200-protocol.md`](newland-cem200-protocol.md).

**Źródła i pewność.** (1) Instrukcja „Sunmi_scanner_Guide_1.0.0” (2019-02-27; skaner 2D Sunmi z firmware'em Newland),
(2) próby z 16 grudnia 2026 (aplikacja-sonda, potem HAL). Oznaczenia: **✔** sprawdzone na sprzęcie, **ⓘ** tylko
z instrukcji, **?** nieznane.

Egzemplarze (`QRYSYS` ✔):

| Numer seryjny | Firmware | Dekoder | Sprzęt | Produkcja | Podstawka |
|---|---|---|---|---|---|
| ND01206303384 | 1.00.013 | 4.07.100.B87M | V1.0 | 2020-06-11 | nie |
| ND10213L02490 | 1.00.014 | 4.07.100.B87M | V1.1 | 2021-03-09 | tak (zapisane `SCNMOD2`) |
| ND10217500948 | 1.00.015 | 4.73.100.B129D1 | V1.2 | 2021-07-13 | tak (czujnik wymusza Sense) |

## 1. Tożsamości USB

Vendor `324F` (ten sam co Sunmi SS2222). Instrukcja podaje stare PID-y `1EAB:1A03/1A06/1A10` ⓘ; skanery na FLEX 3 mają:

| `INTERF` | PID | Nazwa | Interfejsy | Uwagi |
|---|---|---|---|---|
| **`3`** (fabrycznie) | `0041` | `NS021 USB HID Keyboard` | IF0 boot keyboard (3/1/1), EP `81` IN, 8 B; bez OUT | ✔ |
| `5` | `0043` | `NS021 USB HID POS` | IF0 HID POS (3/0/0), EP `81` IN, `02` OUT, 64 B, 1 ms | ✔ |
| `8` | – | CDC | – | ⓘ |

W trybie klawiatury **nie ma kanału komend**: deskryptor raportów (65 B) to zwykła klawiatura boot z wyjściem LED,
bez raportów funkcji ani vendor; `GET_REPORT` zwraca 8 zer dla każdego typu i ID ✔. Odpowiednika `FE 01` z CEM200 brak,
więc komendy wymagają przełączenia na HID POS kodami.

**Kod interfejsu działa od razu** ✔: po `@INTERF5` (albo `@INTERF3`) skaner odłącza się i wraca z nowym PID-em w ok.
0,5–1 s, zanim zeskanuje się `@SETUPE0`. Wybór zostaje we flashu. Przełączenie **nie restartuje skanera**: zapisy `#`
(np. `AIDENA1`, `GRBENA0`) zostają aktywne w nowym trybie aż do odłączenia zasilania ✔, a flash się nie zmienia
(`@AIDENA*` dalej `0`) ✔.

**Pułapka:** odczyt deskryptorów tekstowych o indeksach 1–12 zawiesił ND01206303384 (brak odpowiedzi po indeksie 11,
potem nie działały transfery kontrolne ani reset; pomogło dopiero przepięcie) ✔. Nie odpytywać nieistniejących indeksów.

## 2. Kody konfiguracyjne

Kody to **Code 128 z FNC3** (Reader Initialisation) i treścią tekstową: `@SETUPE1` / `@SETUPE0` (wejście / wyjście
z trybu ustawień), `@INTERF3`, `@INTERF5`, `@INTERF8`, `@QRYSYS`, `@KBWPOR0–9` (odpytywanie klawiatury) ✔/ⓘ. Ten sam tekst
bez FNC3 skaner traktuje jak zwykły kod i go wpisuje ✔. Kody rysowane przez HAL Service (moduł 2 px przy 92,5 dpi,
ok. 7 cm) czytają się ✔.

`@QRYSYS` w trybie klawiatury wpisuje odpowiedź jako tekst (linie kończy Enter + strzałka w dół, znaki bywają gubione);
ND10213L02490 wpisuje zamiast tego 32 bajty binarne, w HID POS odpowiada normalnie ✔.

## 3. Klawiatura: mapowanie klawiszy

Znaki drukowalne w układzie US. Znaki sterujące skaner wysyła klawiszami funkcyjnymi (instrukcja, potwierdzone w `getevent` ✔):

| Klawisz | Bajt | Klawisz | Bajt |
|---|---|---|---|
| KP Enter | `01` | F11 | `10` |
| Caps Lock | `02` | Home | `11` |
| sam Alt | `03` | Print Screen | `12` |
| sam Ctrl | `05` | Backspace | `13` |
| strzałka w lewo | `08` | Shift+Tab | `14` |
| Tab | `09` | F12 | `15` |
| strzałka w dół | `0A` | F1–F10 | `16`–`1F` |
| Delete | `0C` | Esc | `0F` |
| Enter | `0D` | Insert | `0E` |

Kod kończy się Enter (CR); odpowiedzi wieloliniowe mają Enter + strzałkę w dół (CR LF).

## 4. HID POS: raporty i odpowiedzi

Raporty `02` (IN) i `04` (OUT) jak w CEM200 ✔; bajt AIM w raporcie jest zerowy, AIM idzie w treści (`AIDENA1`).

**Różnica:** NS021 wysyła całą odpowiedź — prefiks `02 01 "0000"`, treść i `03` — jako **jedną** wiadomość HID, dzieloną
na raporty z bitem kontynuacji (`QRYSYS`: 4 raporty, 56+56+56+38 B) ✔. CEM200 wysyła te trzy części jako osobne
wiadomości. `NlsReplyAssembler` przyjmuje obie postaci.

## 5. Komendy

Ramka, `#`/`@`, ACK/NAK/ENQ i zapytania `*`/`&`/`^` jak w CEM200 ✔. Dodatkowo:

- **`@KEY*` zwraca wartość z flasha, `#KEY*` bieżącą** ✔ (po `#AIDENA1`: `#AIDENA*` = 1, `@AIDENA*` = 0). HAL czyta
  wartości „sprzed zmian” przez `@…*`, więc po awarii nie musi ich pamiętać.
- `BEEPON` — ENQ (nieznane) ✔: skanera nie da się poprosić o beep.
- `SCNTRG*` — NAK, ale `#SCNTRG1` / `#SCNTRG0` — ACK i działają w trybie Level ✔.
- `EA8REQ`, `MQRENA` — NAK ✔ (brak wymogu dodatku EAN-8 i Micro QR).

Pełny zrzut (wartość bieżąca, z flasha, fabryczna, zakres) z ND10217500948: [`newland-ns021-params.tsv`](newland-ns021-params.tsv).

### 5.1 Sterowanie (ND10217500948 w podstawce)

| Komenda | Wynik |
|---|---|
| `#SCNENA0` / `1` | wyłącza / włącza odczyt, **także spust** (0 odczytów w 15 s) ✔ |
| `#SCNMOD0` + `#SCNTRG1` | jeden odczyt (ok. 0,5–1,7 s) ✔ |
| `#SCNMOD3` | odczyt ciągły ✔ |
| `#SCNMOD0` w podstawce | czujnik podstawki przestawia tryb z powrotem na Sense (`#SCNMOD*` = 2) ✔ |
| Sense (`2`) z fabrycznym `RRDENA1` | kod leżący pod skanerem jest czytany co ok. 1 s ✔ |

Dlatego HAL bramkuje odczyt między sesjami przez `SCNENA`, nie przez `SCNMOD`.

## 6. Niepotwierdzone

- Ustawienia na ND10213L02490 i ND01206303384 w HID POS (zrzut TSV jest z ND10217500948).
- Czy `GRBENA0` wycisza beep na wszystkich wersjach firmware'u.
- Tryb CDC (`@INTERF8`) i jego PID.
