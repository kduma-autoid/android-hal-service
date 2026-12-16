# Printers

The `printer` interface supports several ways to print. Check `system.describe` for the features advertised by the device’s provider. Possible features include `escpos`, `tspl`, `zpl`, `image`, and `cut`. Raw commands accept base64-encoded bytes in the corresponding printer language.

## `printer.printEscPos` {#printer-printescpos}

Use a provider that supports `escpos` and a token with the `printer` permission. These examples reuse the client or session from [First command](/getting-started/first-command). `SEFMIFNlcnZpY2UK` encodes the text “HAL Service” followed by a newline.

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

The SDK exposes the provider as metadata. In HTTP, read the `X-Hal-Provider` header. In WebSocket, read the `provider` field alongside `result`. After a timeout, check whether the printer already received the command before retrying.

To select a specific printer, use a [provider suffix](/guides/provider-selection). TypeScript also offers the `@kduma-autoid/hal-client-plugin-sunmi-printer-facade` package.
