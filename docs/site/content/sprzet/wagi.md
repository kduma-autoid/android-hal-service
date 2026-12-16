# Wagi

Interfejs `scale` udostępnia ostatni odczyt oraz strumień zmian. Dostępny provider może zależeć od podłączonego urządzenia, np. `dymo.m10` obsługuje wagę Dymo M10. Token potrzebuje uprawnienia `scale`.

| API | Znaczenie |
| --- | --- |
| `scale.getInfo` | Nazwa wagi, stan połączenia i ostatni odczyt, jeśli istnieje |
| `scale.getWeight` | Ostatni odczyt, gdy waga dostarcza dane |
| `scale.onWeight` | Nowy odczyt po zmianie masy, stabilności lub statusu |
| `scale.onStatus` | Zmiana statusu, także przejście w `offline` |

```ts
const weight = await client.execute('scale.getWeight', {});
console.log(weight);
```

Odczyt zawiera `grams`, `value`, `unit`, `status` i `stable`. Do porównywania pomiarów w jednej jednostce użyj `grams`, a przy zatwierdzaniu pomiaru uwzględnij `stable`. Przed pierwszym odczytem lub po utracie odczytów `getWeight` może zwrócić `unavailable`.
