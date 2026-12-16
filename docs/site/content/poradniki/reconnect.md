# Ponowne połączenie

W aplikacji rozróżnij dostępność transportu i ważność tokenu. Kanał może działać, podczas gdy dostęp został odwołany, albo klient może wykonywać komendy HTTP podczas ponownego łączenia gniazda zdarzeń.

## TypeScript i web

SDK WebSocket domyślnie ponawia połączenia z rosnącym opóźnieniem do 30 sekund. Po powrocie gniazda odtwarza autoryzację i aktywne subskrypcje. Przez `onConnectionStateChange` obserwuj połączenie, a przez `onAuthStateChange` stan tokenu. Zachowaj zwracane funkcje i wywołaj je przy kończeniu nasłuchu.

`heartbeatInterval` domyślnie wynosi 10 sekund, a `heartbeatTimeout` 5 sekund. `autoReconnect`, `maxReconnectAttempts` i `maxReconnectDelay` sterują ponawianiem połączenia.

## Android i własny klient

SDK Android próbuje ponownie związać się z usługą, otworzyć nową sesję i przywrócić jej stan. Aplikacja z osadzonymi pluginami może w tym czasie obsługiwać dostępne trasy lokalne. W surowym WebSocket otwarcie nowego gniazda oznacza nową sesję. Przed subskrypcją ponownie wyślij `authenticate`.

Rozłączenie lub timeout po wysłaniu komendy nie przesądza, czy sprzęt ją wykonał. Ustal stan skutków operacji przed ponowieniem np. wydruku. Zdarzenie, które przyszło podczas niedostępności kanału, może zostać pominięte. Po powrocie odczytaj aktualny stan lub katalog.
