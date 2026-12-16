# Drukarki

Interfejs `printer` opisuje kilka sposobów drukowania. Sprawdź w `system.describe`, jakie cechy zgłasza provider wybrany dla urządzenia. Dostępne cechy mogą obejmować `escpos`, `tspl`, `zpl`, `image` i `cut`. Komendy surowe przyjmują bajty danego języka zakodowane w base64.

## `printer.printEscPos` {#printer-printescpos}

Użyj providera z włączoną cechą `escpos` i tokenu z uprawnieniem `printer`. Poniższe zakładki korzystają z klienta lub sesji utworzonej w [pierwszej komendzie](/start/komenda). `SEFMIFNlcnZpY2UK` to tekst „HAL Service” zakończony znakiem nowej linii.

::: code-group

```ts [TypeScript]
await client.execute('printer.printEscPos', { data: 'SEFMIFNlcnZpY2UK' }, {
  onMeta: ({ provider }) => console.log(provider),
});
```

```ts [Expo]
await client.execute('printer.printEscPos', { data: 'SEFMIFNlcnZpY2UK' }, {
  onMeta: ({ provider, local }) => console.log(provider, local),
});
```

```ts [Capacitor]
await client.execute('printer.printEscPos', { data: 'SEFMIFNlcnZpY2UK' }, {
  onMeta: ({ provider, local }) => console.log(provider, local),
});
```

```kotlin [Kotlin]
val result = client.execute("printer.printEscPos", """{"data":"SEFMIFNlcnZpY2UK"}""")
println(result.provider)
```

```java [Java]
client.executeAsync(
    "printer.printEscPos",
    "{\"data\":\"SEFMIFNlcnZpY2UK\"}",
    result -> System.out.println(result.getProvider()),
    error -> System.err.println(error.getMessage())
);
```

```sh [HTTP]
curl --fail-with-body -i "$BASE_URL/api/execute" \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"method":"printer.printEscPos","params":{"data":"SEFMIFNlcnZpY2UK"}}'
```

```json [WebSocket]
{"id":"4","type":"command","method":"printer.printEscPos","params":{"data":"SEFMIFNlcnZpY2UK"}}
```

:::

W SDK provider przychodzi jako metadane. Dla HTTP znajdziesz go w nagłówku `X-Hal-Provider`, a dla WebSocket w polu `provider` obok `result`. Po przekroczeniu limitu czasu ustal stan wydruku przed ponowieniem. Komenda mogła dotrzeć do sprzętu przed utratą odpowiedzi.

Jeśli aplikacja ma wybrać konkretną drukarkę, użyj [sufiksu providera](/poradniki/providerzy). W TypeScript dostępna jest również fasada `@kduma-autoid/hal-client-plugin-sunmi-printer-facade`.
