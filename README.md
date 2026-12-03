# Sense

Server-to-client sync, NBT persistence and RPC for Fabric 1.18.2 block entities, declared with Kotlin delegated properties.

```kotlin
class Furnace(pos: BlockPos, state: BlockState) : ManagedBlockEntity(MyMod.FURNACE_TYPE, pos, state) {
    var fuel by managed(0).persisted().dropSaved()     // saved, and kept on the dropped item
    var progress by managed(0).synced()                // sent to nearby clients
    var lit by managed(false).synced().persisted().rerender()
}
```

## Guide

This guide builds a furnace-like block whose state is saved with the world, shown on clients, and controlled from a client button.

### 1. Write the block entity

Extend `ManagedBlockEntity` and declare each piece of state with `managed(initial)` followed by its options:

```kotlin
class Furnace(pos: BlockPos, state: BlockState) : ManagedBlockEntity(MyMod.FURNACE_TYPE, pos, state) {
    var fuel by managed(0).persisted("Fuel").dropSaved()
    var progress by managed(0).synced()
    var lit by managed(false).synced().persisted().rerender()
    var owner by managed<UUID?>(null, TypeAdapters.UUID.nullable()).persisted()
    var mode by managed(Mode.NORMAL, TypeAdapters.enum<Mode>()).synced().persisted()
        .onClientUpdate { old, new -> if (new == Mode.FAST) playFastSound() }

    fun serverTick() {
        if (fuel <= 0) {
            lit = false
            return
        }
        lit = true
        fuel--
        progress = (progress + 1) % 200
    }
}

enum class Mode { NORMAL, FAST }
```

Each property needs `synced()`, `persisted()`, or both:

| Option | Effect |
| --- | --- |
| `synced()` | Sent to every client tracking the block entity |
| `persisted(key)` | Saved to NBT under `key`, or under the property name when `key` is omitted |
| `dropSaved()` | Also written to the dropped item, and restored when that item is placed |
| `onClientUpdate { old, new -> }` | Runs on the client after a synced value arrives |
| `rerender()` | Redraws the block on the client after the value arrives |

Assign properties as usual. Sense compares the new value with the old one and does nothing when they are equal. A real change to a persisted property marks the block entity for saving, and a real change to a synced property is sent to clients at the end of the tick. All changes made in one tick are sent together, in one packet per chunk, and each block entity sends only the properties that changed. For list, set and map properties, only the changed elements or entries are sent; the server keeps a copy of each collection as last sent to compare against.

Change properties on the server thread only. Synced values set on the client are overwritten by the next update from the server.

### 2. Register the block and its type

Register them as with any other block entity:

```kotlin
class FurnaceBlock(props: Properties) : BaseEntityBlock(props) {
    override fun newBlockEntity(pos: BlockPos, state: BlockState) = Furnace(pos, state)

    override fun getRenderShape(state: BlockState) = RenderShape.MODEL

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>) =
        if (level.isClientSide) null
        else createTickerHelper(type, MyMod.FURNACE_TYPE) { _, _, _, be -> be.serverTick() }
}

object MyMod : ModInitializer {
    val FURNACE = FurnaceBlock(BlockBehaviour.Properties.of(Material.STONE))
    lateinit var FURNACE_TYPE: BlockEntityType<Furnace>

    override fun onInitialize() {
        val id = ResourceLocation("mymod", "furnace")
        Registry.register(Registry.BLOCK, id, FURNACE)
        Registry.register(Registry.ITEM, id, BlockItem(FURNACE, Item.Properties()))
        FURNACE_TYPE = Registry.register(
            Registry.BLOCK_ENTITY_TYPE, id,
            FabricBlockEntityTypeBuilder.create(::Furnace, FURNACE).build(),
        )
    }
}
```

That is all the setup Sense needs. It registers its own packets and tick hook when it loads.

### 3. Read synced state on the client

On the client, read properties directly, for example from a block entity renderer or a screen:

```kotlin
override fun render(be: Furnace, partialTick: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int, overlay: Int) {
    if (be.lit) renderFlame(pose, buffers, be.progress / 200f)
}
```

Only `synced()` properties have meaningful values on the client. A property that is only `persisted()`, such as `fuel` above, keeps its initial value there.

### 4. Change values in place

Sense notices a change only when you assign the property. If you change an object in place, such as an `ItemStack`'s count or a mutable list, call `markDirty`:

```kotlin
var output by managed(ItemStack.EMPTY, TypeAdapters.ITEM_STACK).synced().persisted()

fun addOutput(count: Int) {
    output.grow(count)
    managedStorage.markDirty(Furnace::output)
}
```

Assigning a new value instead, such as `output = output.copy().also { it.grow(count) }`, also works. To resend every synced property, call `forceSync()`.

### 5. Keep data on the dropped item

`dropSaved()` properties can be written to the block's item with `createDropStack()`. Vanilla reads them back when the item is placed. Use it for pick-block:

```kotlin
override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
    (level.getBlockEntity(pos) as? Furnace)?.createDropStack() ?: super.getCloneItemStack(level, pos, state)
```

For the item dropped when the block is broken, either add a `copy_nbt` function to the block's loot table that copies the keys into `BlockEntityTag`, or override `playerWillDestroy` and drop `createDropStack()` yourself. `saveDropData(stack)` writes the same data into an existing stack.

### 6. Call the server from the client

Use `serverRpc` for actions a player triggers, such as a button in a screen. The handler runs on the server with the player who sent it:

```kotlin
class Furnace(...) : ManagedBlockEntity(...) {
    val setMode by serverRpc(TypeAdapters.enum<Mode>()) { player, mode -> this.mode = mode }
    val reset by serverRpc { player -> progress = 0 }
}

// in a client screen
addRenderableWidget(Button(x, y, 80, 20, TextComponent("Fast")) { furnace.setMode.toServer(Mode.FAST) })
```

The server ignores a call unless the block entity's chunk is loaded and the player is within 8 blocks of it. Calls that refer to an unknown RPC, or whose argument does not decode exactly, are logged and dropped. Still validate the argument itself in your handler, because any client can send any value.

Use `clientRpc` for one-off server events that are not worth storing as state, such as particles or sounds:

```kotlin
val burst by clientRpc<Int> { count -> spawnParticles(count) }

burst.toTracking(12)              // every client tracking the block entity
burst.toPlayer(player, 12)        // one player
```

Each RPC takes at most one argument. To pass more, use a list, a map, or your own adapter.

### 7. Use other types

`managed(initial)` and `serverRpc<T>` / `clientRpc<T>` find built-in adapters for `Boolean`, `Int`, `Long`, `Float`, `Double`, `String`, `UUID`, `BlockPos`, `ResourceLocation`, `ItemStack` and `CompoundTag`. For other types, pass an adapter:

```kotlin
var mode by managed(Mode.NORMAL, TypeAdapters.enum<Mode>()).synced()
var filter by managed(Items.AIR, TypeAdapters.registry(Registry.ITEM)).synced().persisted()
var slots by managed(listOf<ItemStack>(), TypeAdapters.ITEM_STACK.list()).synced().persisted()
var tags by managed(setOf<String>(), TypeAdapters.STRING.set()).persisted()
var counts by managed(mapOf<BlockPos, Int>(), TypeAdapter.map(TypeAdapters.BLOCK_POS, TypeAdapters.INT)).synced()
var target by managed<BlockPos?>(null, TypeAdapters.BLOCK_POS.nullable()).synced()
```

For your own types, build a `TypeAdapter` from a Mojang `Codec`, used for saving, and a `NetCodec`, used for packets:

```kotlin
data class Heat(val current: Int, val max: Int)

val HEAT = TypeAdapter(
    RecordCodecBuilder.create<Heat> { i ->
        i.group(
            Codec.INT.fieldOf("current").forGetter(Heat::current),
            Codec.INT.fieldOf("max").forGetter(Heat::max),
        ).apply(i, ::Heat)
    },
    NetCodec.of({ buf, h -> buf.writeVarInt(h.current); buf.writeVarInt(h.max) }) { Heat(it.readVarInt(), it.readVarInt()) },
)

var heat by managed(Heat(0, 1000), HEAT).synced().persisted()
```

`TypeAdapter` also takes an `equals` function, used to skip assignments that change nothing, and a `copy` function. Pass them for types whose `equals` compares identity, as `ItemStack` does. For a quick adapter, `codec.toNetCodec()` sends the value as NBT, at the cost of bigger packets.

## Things to know

- **Declaration order matters.** Properties and RPCs are numbered in the order they are declared, with superclass properties first. Server and client must run the same version of your mod: a mismatch in the number of properties is detected, and the update is rejected and logged.
- **Saves are forgiving.** On load, a missing key keeps the property's initial value, an unknown key is ignored, and an invalid value is logged and skipped. You can add and remove persisted properties between versions. Enums are saved by name, so you can reorder them but not rename them.
- **Renaming a persisted property changes its NBT key**, unless you pass the old key to `persisted("OldName")`.
- **Your own NBT still works.** Override `saveAdditional` and `load` and call `super` to keep the managed properties. In `load`, a tag that contains `ManagedBlockEntity.SYNC_KEY` is a sync update from the server, not a save.
- **Changes nobody sees are not queued.** If no player is tracking the block entity at the end of a tick, its pending changes are dropped. A player who starts tracking it later receives the full synced state with the chunk.