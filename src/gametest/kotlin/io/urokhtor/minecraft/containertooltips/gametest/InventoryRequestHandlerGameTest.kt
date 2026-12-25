package io.urokhtor.minecraft.containertooltips.gametest

import io.urokhtor.minecraft.containertooltips.InventoryRequestHandler
import io.urokhtor.minecraft.containertooltips.InventoryResponsePayload
import net.fabricmc.fabric.api.gametest.v1.GameTest
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.Container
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

    @GameTest
    fun chest(helper: GameTestHelper) = verifyContainer(helper, Blocks.CHEST, 27)

    @GameTest
    fun trappedChest(helper: GameTestHelper) = verifyContainer(helper, Blocks.TRAPPED_CHEST, 27)

    @GameTest
    fun barrel(helper: GameTestHelper) = verifyContainer(helper, Blocks.BARREL, 27)

    @GameTest
    fun shulkerBox(helper: GameTestHelper) = verifyContainer(helper, Blocks.SHULKER_BOX, 27)

    @GameTest
    fun hopper(helper: GameTestHelper) = verifyContainer(helper, Blocks.HOPPER, 5)

    @GameTest
    fun dispenser(helper: GameTestHelper) = verifyContainer(helper, Blocks.DISPENSER, 9)

    @GameTest
    fun dropper(helper: GameTestHelper) = verifyContainer(helper, Blocks.DROPPER, 9)

    @GameTest
    fun crafter(helper: GameTestHelper) = verifyContainer(helper, Blocks.CRAFTER, 9)

    @GameTest
    fun furnace(helper: GameTestHelper) = verifyContainer(helper, Blocks.FURNACE, 3)

    @GameTest
    fun blastFurnace(helper: GameTestHelper) = verifyContainer(helper, Blocks.BLAST_FURNACE, 3)

    @GameTest
    fun smoker(helper: GameTestHelper) = verifyContainer(helper, Blocks.SMOKER, 3)

    /** Both halves must return the contents of the whole chest. */
    @GameTest
    fun doubleChest(helper: GameTestHelper) {
        val otherPosition = position.east()
        val chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH)
        helper.setBlock(position, chest.setValue(ChestBlock.TYPE, ChestType.LEFT))
        helper.setBlock(otherPosition, chest.setValue(ChestBlock.TYPE, ChestType.RIGHT))
        container(helper, position).setItem(0, ItemStack(Items.DIAMOND, 3))
        container(helper, otherPosition).setItem(26, ItemStack(Items.APPLE, 7))

        val player = createPlayer(helper)
        listOf(position, otherPosition).forEach { half ->
            // The right half's slots come first, as in the chest screen.
            verifyResponse(
                helper, request(helper, player, half), 54,
                mapOf(26 to ItemStack(Items.APPLE, 7), 27 to ItemStack(Items.DIAMOND, 3))
            )
        }
        helper.succeed()
    }

    /** Ender chest contents belong to the player and not to the block. */
    @GameTest
    fun enderChest(helper: GameTestHelper) {
        helper.setBlock(position, Blocks.ENDER_CHEST)

        val player = createPlayer(helper)
        player.enderChestInventory.setItem(4, ItemStack(Items.DIAMOND, 3))
        verifyResponse(
            helper, request(helper, player, position), 27, mapOf(4 to ItemStack(Items.DIAMOND, 3))
        )
        helper.succeed()
    }

    @GameTest
    fun unopenedLootChestIsHidden(helper: GameTestHelper) = verifyLootIsHidden(helper, Blocks.CHEST)

    @GameTest
    fun unopenedLootBarrelIsHidden(helper: GameTestHelper) = verifyLootIsHidden(helper, Blocks.BARREL)

    @GameTest
    fun blockWithoutInventoryIsIgnored(helper: GameTestHelper) {
        helper.setBlock(position, Blocks.STONE)

        val player = createPlayer(helper)
        helper.assertTrue(request(helper, player, position) == null, "Expected no response for stone")
        helper.succeed()
    }

    private fun verifyContainer(helper: GameTestHelper, block: Block, expectedSize: Int) {
        helper.setBlock(position, block)
        val lastSlot = expectedSize - 1
        container(helper, position).apply {
            setItem(0, ItemStack(Items.DIAMOND, 3))
            setItem(lastSlot, ItemStack(Items.APPLE, 7))
        }

        val player = createPlayer(helper)
        val response = request(helper, player, position)
        verifyResponse(
            helper, response, expectedSize,
            mapOf(0 to ItemStack(Items.DIAMOND, 3), lastSlot to ItemStack(Items.APPLE, 7))
        )
        val expectedName = helper.getBlockEntity(position, BaseContainerBlockEntity::class.java).displayName.string
        helper.assertValueEqual(response!!.name, expectedName, "container name")
        helper.succeed()
    }

    private fun verifyLootIsHidden(helper: GameTestHelper, block: Block) {
        helper.setBlock(position, block)
        val blockEntity = helper.getBlockEntity(position, RandomizableContainerBlockEntity::class.java)
        blockEntity.setLootTable(BuiltInLootTables.SIMPLE_DUNGEON)

        val player = createPlayer(helper)
        helper.assertTrue(request(helper, player, position) == null, "Unopened loot must not be sent")
        helper.assertTrue(blockEntity.lootTable != null, "Looking at a container must not generate its loot")
        helper.succeed()
    }

    private fun verifyResponse(
        helper: GameTestHelper,
        response: InventoryResponsePayload?,
        expectedSize: Int,
        expectedItems: Map<Int, ItemStack>
    ) {
        helper.assertTrue(response != null, "Expected a response")
        helper.assertValueEqual(response!!.maxSize, expectedSize, "maximum size")
        helper.assertValueEqual(response.items.size, expectedSize, "number of slots")
        response.items.forEachIndexed { slot, actual ->
            val expected = expectedItems[slot] ?: ItemStack.EMPTY
            helper.assertTrue(ItemStack.matches(expected, actual), "Slot $slot: expected $expected but was $actual")
        }
    }

    private fun container(helper: GameTestHelper, position: BlockPos): Container =
        helper.getBlockEntity(position, BaseContainerBlockEntity::class.java)

    private fun request(helper: GameTestHelper, player: ServerPlayer, position: BlockPos) =
        InventoryRequestHandler().createResponse(player, helper.absolutePos(position))

    private fun createPlayer(helper: GameTestHelper) =
        helper.makeMockServerPlayer(GameType.SURVIVAL) as ServerPlayer
}
