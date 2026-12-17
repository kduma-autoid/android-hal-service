# Android Java

Use the Maven dependency `dev.duma.android.hal:hal-client:__HAL_VERSION__`. [Configure the Maven repository](/getting-started/installation).

Start with `HalClient.builder(context)`, then use callback-based methods such as `requestTokenAsync`, `executeAsync`, and `getDescribeAsync`. Callbacks run on the main thread by default. Use the builder's `callbackExecutor` option to set a different executor.

`executeAsync` returns a `Cancellable`. Calling `cancel()` before completion suppresses the operation's callback. Read the result with `getBody()` and metadata with `getProvider()` and `getExecutedLocally()`. `on(pattern, listener, onError)` returns a `Subscription`. Close it when you finish listening, and close the client when you finish using it.

[Java example](/examples/java) · [Kotlin / Java reference](/api/android)
