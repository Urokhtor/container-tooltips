package io.urokhtor.minecraft.containertooltips.gametest

import io.urokhtor.minecraft.containertooltips.InventoryRequestHandler
import io.urokhtor.minecraft.containertooltips.InventoryResponsePayload
import net.fabricmc.fabric.api.gametest.v1.GameTest
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity
import net.minecraft.world.level.block.state.properties.ChestType
import net.minecraft.world.level.storage.loot.BuiltInLootTables

/**
 * Checks what the server sends to the client for each supported container type.
 */
class InventoryRequestHandlerGameTest {

    private val position = BlockPos(1, 1, 1)
    private val diamonds get() = ItemStack(Items.DIAMOND, 3)
    private val apples get() = ItemStack(Items.APPLE, 7)

    @GameTest
    fun chest(helper: GameTestHelper) = helper.verifyContainer(Blocks.CHEST, size = 27)

    @GameTest
    fun trappedChest(helper: GameTestHelper) = helper.verifyContainer(Blocks.TRAPPED_CHEST, size = 27)

    @GameTest
    fun barrel(helper: GameTestHelper) = helper.verifyContainer(Blocks.BARREL, size = 27)

    @GameTest
    fun shulkerBox(helper: GameTestHelper) = helper.verifyContainer(Blocks.SHULKER_BOX, size = 27)

    @GameTest
    fun hopper(helper: GameTestHelper) = helper.verifyContainer(Blocks.HOPPER, size = 5)

    @GameTest
    fun dispenser(helper: GameTestHelper) = helper.verifyContainer(Blocks.DISPENSER, size = 9)

    @GameTest
    fun dropper(helper: GameTestHelper) = helper.verifyContainer(Blocks.DROPPER, size = 9)

    @GameTest
    fun crafter(helper: GameTestHelper) = helper.verifyContainer(Blocks.CRAFTER, size = 9)

    @GameTest
    fun furnace(helper: GameTestHelper) = helper.verifyContainer(Blocks.FURNACE, size = 3)

    @GameTest
    fun blastFurnace(helper: GameTestHelper) = helper.verifyContainer(Blocks.BLAST_FURNACE, size = 3)

    @GameTest
    fun smoker(helper: GameTestHelper) = helper.verifyContainer(Blocks.SMOKER, size = 3)

    @GameTest
    fun bothHalvesOfDoubleChestShowWholeChest(helper: GameTestHelper) = with(helper) {
        val left = position
        val right = position.east()
        placeDoubleChest(left, right)
        putItem(left, slot = 0, diamonds)
        putItem(right, slot = 26, apples)

        val player = createPlayer()

        // The right half's slots come first, as in the chest screen.
        listOf(left, right).forEach { half ->
            assertContents(requestInventory(player, half), size = 54, 26 to apples, 27 to diamonds)
        }
        succeed()
    }

    @GameTest
    fun enderChestShowsPlayersOwnItems(helper: GameTestHelper) = with(helper) {
        setBlock(position, Blocks.ENDER_CHEST)
        val player = createPlayer()
        player.enderChestInventory.setItem(4, diamonds)

        val response = requestInventory(player, position)

        assertContents(response, size = 27, 4 to diamonds)
        succeed()
    }

    @GameTest
    fun unopenedLootChestIsHidden(helper: GameTestHelper) = helper.verifyLootIsHidden(Blocks.CHEST)

    @GameTest
    fun unopenedLootBarrelIsHidden(helper: GameTestHelper) = helper.verifyLootIsHidden(Blocks.BARREL)

    @GameTest
    fun blockWithoutInventoryIsIgnored(helper: GameTestHelper) = with(helper) {
        setBlock(position, Blocks.STONE)

        val response = requestInventory(createPlayer(), position)

        assertTrue(response == null, "Expected no response for stone")
        succeed()
    }

    // Verifications shared by several container types

    private fun GameTestHelper.verifyContainer(block: Block, size: Int) {
        val lastSlot = size - 1
        setBlock(position, block)
        putItem(position, slot = 0, diamonds)
        putItem(position, slot = lastSlot, apples)

        val response = requestInventory(createPlayer(), position)

        assertContents(response, size, 0 to diamonds, lastSlot to apples)
        assertValueEqual(response!!.name, containerAt(position).displayName.string, "container name")
        succeed()
    }

    private fun GameTestHelper.verifyLootIsHidden(block: Block) {
        setBlock(position, block)
        val container = getBlockEntity(position, RandomizableContainerBlockEntity::class.java)
        container.setLootTable(BuiltInLootTables.SIMPLE_DUNGEON)

        val response = requestInventory(createPlayer(), position)

        assertTrue(response == null, "Unopened loot must not be sent")
        assertTrue(container.lootTable != null, "Looking at a container must not generate its loot")
        succeed()
    }

    // Setup

    private fun GameTestHelper.placeDoubleChest(left: BlockPos, right: BlockPos) {
        val chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH)
        setBlock(left, chest.setValue(ChestBlock.TYPE, ChestType.LEFT))
        setBlock(right, chest.setValue(ChestBlock.TYPE, ChestType.RIGHT))
    }

    private fun GameTestHelper.putItem(position: BlockPos, slot: Int, item: ItemStack) =
        containerAt(position).setItem(slot, item)

    private fun GameTestHelper.containerAt(position: BlockPos) =
        getBlockEntity(position, BaseContainerBlockEntity::class.java)

    private fun GameTestHelper.createPlayer() = makeMockServerPlayer(GameType.SURVIVAL) as ServerPlayer

    // Request and response

    private fun GameTestHelper.requestInventory(player: ServerPlayer, position: BlockPos) =
        InventoryRequestHandler().createResponse(player, absolutePos(position))

    /** Slots that are not listed in [expectedItems] must be empty. */
    private fun GameTestHelper.assertContents(
        response: InventoryResponsePayload?,
        size: Int,
        vararg expectedItems: Pair<Int, ItemStack>
    ) {
        assertTrue(response != null, "Expected a response")
        assertValueEqual(response!!.maxSize, size, "maximum size")
        assertValueEqual(response.items.size, size, "number of slots")

        val expectedBySlot = expectedItems.toMap()
        response.items.forEachIndexed { slot, actual ->
            val expected = expectedBySlot[slot] ?: ItemStack.EMPTY
            assertTrue(ItemStack.matches(expected, actual), "Slot $slot: expected $expected but was $actual")
        }
    }
}
