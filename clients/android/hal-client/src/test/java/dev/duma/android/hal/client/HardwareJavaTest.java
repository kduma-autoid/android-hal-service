package dev.duma.android.hal.client;

import dev.duma.android.hal.client.hardware.LightClient;
import dev.duma.android.hal.client.hardware.SunmiPrinterxDrawerClient;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HardwareJavaTest {
    @Test void buildsRequestsWithAndWithoutOptionalFields() {
        assertNull(new SunmiPrinterxDrawerClient.IsOpenRequest.Builder().build().getPrinterId());
        assertEquals("green", new LightClient.OnRequest.Builder().setColor("green").build().getColor());
        assertThrows(IllegalArgumentException.class, () -> new LightClient.OnRequest.Builder().build());
    }

    // Compile the real callback types without binding a service.
    Cancellable checkDrawer(HalClient client) {
        return new SunmiPrinterxDrawerClient(client).isOpenAsync(
            new SunmiPrinterxDrawerClient.IsOpenRequest.Builder().build(),
            result -> assertTrue(result.getResult()), failure -> fail(failure.getMessage()));
    }
}
