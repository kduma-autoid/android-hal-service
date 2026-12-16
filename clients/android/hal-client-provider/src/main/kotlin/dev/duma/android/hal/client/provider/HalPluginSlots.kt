package dev.duma.android.hal.client.provider

/**
 * Fixed provider components. Android needs a distinct manifest component per exported plugin, and an
 * app's plugin set is only known at build time, so the SDK ships 16 slots; each `<service>` entry names the
 * plugin it serves in its `plugin.id` meta-data. Declare only as many as the app has SHARED plugins.
 */
class HalPluginSlot0 : HalSharedPluginService()
class HalPluginSlot1 : HalSharedPluginService()
class HalPluginSlot2 : HalSharedPluginService()
class HalPluginSlot3 : HalSharedPluginService()
class HalPluginSlot4 : HalSharedPluginService()
class HalPluginSlot5 : HalSharedPluginService()
class HalPluginSlot6 : HalSharedPluginService()
class HalPluginSlot7 : HalSharedPluginService()
class HalPluginSlot8 : HalSharedPluginService()
class HalPluginSlot9 : HalSharedPluginService()
class HalPluginSlot10 : HalSharedPluginService()
class HalPluginSlot11 : HalSharedPluginService()
class HalPluginSlot12 : HalSharedPluginService()
class HalPluginSlot13 : HalSharedPluginService()
class HalPluginSlot14 : HalSharedPluginService()
class HalPluginSlot15 : HalSharedPluginService()
