package io.urokhtor.minecraft.containertooltips.gametest

import com.mojang.blaze3d.platform.InputConstants
import io.urokhtor.minecraft.containertooltips.Container
import io.urokhtor.minecraft.containertooltips.CurrentContainerContext
import io.urokhtor.minecraft.containertooltips.configuration.Configuration
import me.shedaniel.autoconfig.AutoConfig
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity
import java.awt.image.BufferedImage
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * Plays through the whole mod in a real client: looking at containers, the network round trip, rendering, hiding the
 * tooltip while a screen is open, and the key binding.
 *
 * Whether the tooltip is on screen is decided by comparing the slot area of screenshots taken during the same run, so
 * there are no reference images to update when Minecraft's visuals change.
 */
@Suppress("UnstableApiUsage")
class ContainerTooltipClientGameTest : FabricClientGameTest {

    override fun runTest(context: ClientGameTestContext) {
        val configuration = AutoConfig.getConfigHolder(Configuration::class.java).config
        configuration.showAutomatically = true

        context.worldBuilder().create().use { world ->
            world.connection.waitForChunksRender()
            val origin = world.server.computeOnServer<BlockPos, RuntimeException> {
                world.connection.serverPlayer.blockPosition()
            }
            val chest = origin.south(2)
            val emptyBarrel = origin.east(2)
            placeContainer(world, chest, Blocks.CHEST, ItemStack(Items.DIAMOND, 3))
            placeContainer(world, emptyBarrel, Blocks.BARREL, ItemStack.EMPTY)
            world.connection.waitForClientboundPackets()

            // Looking at a chest shows its contents.
            context.input.lookAt(chest)
            val container = waitForContainer(context, "the chest") { !it.isEmpty() }
            check(container.inventory.size == 27) { "Expected 27 slots but got ${container.inventory.size}" }
            check(ItemStack.matches(container.inventory[0], ItemStack(Items.DIAMOND, 3))) {
                "Expected 3 diamonds in the first slot but got ${container.inventory[0]}"
            }
            val shown = captureSlots(context, "chest-tooltip")

            // The key binding shows the tooltip only while the key is held.
            configuration.showAutomatically = false
            val hidden = captureSlots(context, "key-not-held")
            check(difference(shown, hidden) > VISIBLE_CHANGE) {
                "Screenshots 'chest-tooltip' and 'key-not-held' look the same: the tooltip either never appeared or " +
                    "is visible without holding the key"
            }

            val key = configuration.showWithKeyCode.keyCode
            context.input.holdKey(key)
            assertShown(context, shown, "key-held")
            context.input.releaseKey(key)
            assertHidden(context, shown, "key-released")
            configuration.showAutomatically = true
            assertShown(context, shown, "shown-automatically-again")

            // Screens hide the tooltip, and closing them brings it back.
            context.input.pressKey { it.keyChat }
            context.waitForScreen(ChatScreen::class.java)
            assertHidden(context, shown, "chat-open")
            closeScreen(context)
            assertShown(context, shown, "chat-closed")

            // Enter closes the chat through a different code path than Escape.
            context.input.pressKey { it.keyChat }
            context.waitForScreen(ChatScreen::class.java)
            context.input.pressKey(InputConstants.KEY_RETURN)
            context.waitFor { it.gui.screen() == null }
            assertShown(context, shown, "chat-closed-with-enter")

            context.input.pressKey { it.keyInventory }
            context.waitFor { it.gui.screen() is AbstractContainerScreen<*> }
            closeScreen(context)
            assertShown(context, shown, "inventory-closed")

            // Other mods, such as ItemSwapper, close their screens without calling onClose.
            context.setScreen { object : Screen(Component.literal("Screen from another mod")) {} }
            assertHidden(context, shown, "mod-screen-open")
            context.runOnClient<RuntimeException> { it.gui.setScreen(null) }
            assertShown(context, shown, "mod-screen-closed")

            // The server can also close a screen, for example when an open container is broken.
            world.server.runOnServer<RuntimeException> {
                val container = world.connection.serverLevel.getBlockEntity(chest) as BaseContainerBlockEntity
                world.connection.serverPlayer.openMenu(container)
            }
            context.waitFor { it.gui.screen() is AbstractContainerScreen<*> }
            world.server.runOnServer<RuntimeException> { world.connection.serverPlayer.closeContainer() }
            context.waitFor { it.gui.screen() == null }
            assertShown(context, shown, "screen-closed-by-server")

            // Looking at an empty container replaces the contents.
            context.input.lookAt(emptyBarrel)
            waitForContainer(context, "the empty barrel") { it.isEmpty() }
            assertHidden(context, shown, "empty-barrel-tooltip")

            // Looking away clears the tooltip.
            context.input.lookAt(origin.above(20))
            context.waitFor { CurrentContainerContext.get() == null }
            context.takeScreenshot("looking-away")
        }
    }

    private fun placeContainer(world: TestSingleplayerContext, position: BlockPos, block: Block, item: ItemStack) {
        world.server.runOnServer<RuntimeException> {
            val level = world.connection.serverLevel
            level.setBlockAndUpdate(position, block.defaultBlockState())
            (level.getBlockEntity(position) as BaseContainerBlockEntity).setItem(0, item)
        }
    }

    private fun waitForContainer(
        context: ClientGameTestContext,
        description: String,
        predicate: (Container) -> Boolean
    ): Container {
        try {
            context.waitFor { CurrentContainerContext.get()?.let(predicate) ?: false }
        } catch (error: AssertionError) {
            throw AssertionError("Did not receive the contents of $description", error)
        }
        return CurrentContainerContext.get()!!
    }

    private fun closeScreen(context: ClientGameTestContext) {
        context.input.pressKey(InputConstants.KEY_ESCAPE)
        context.waitFor { it.gui.screen() == null }
    }

    private fun assertShown(context: ClientGameTestContext, shown: BufferedImage, name: String) {
        val difference = difference(shown, captureSlots(context, name))
        check(difference < SAME_IMAGE) { "Tooltip is not visible in screenshot '$name' ($difference differs)" }
    }

    private fun assertHidden(context: ClientGameTestContext, shown: BufferedImage, name: String) {
        val difference = difference(shown, captureSlots(context, name))
        check(difference > VISIBLE_CHANGE) { "Tooltip is still visible in screenshot '$name' ($difference differs)" }
    }

    /** Takes a screenshot and crops it to the inside of the slot grid, where the tooltip covers the world completely. */
    private fun captureSlots(context: ClientGameTestContext, name: String): BufferedImage {
        context.waitTicks(2)
        val path: Path = context.takeScreenshot("container-tooltips-$name")
        val image = ImageIO.read(path.toFile())
        val scale = context.computeOnClient<Int, RuntimeException> { it.window.guiScale }
        return image.getSubimage(image.width / 2 - 75 * scale, 25 * scale, 150 * scale, 48 * scale)
    }

    /** Returns the share of pixels that are clearly different, from 0 to 1. */
    private fun difference(first: BufferedImage, second: BufferedImage): Double {
        var different = 0
        for (y in 0 until first.height) {
            for (x in 0 until first.width) {
                val a = first.getRGB(x, y)
                val b = second.getRGB(x, y)
                if (listOf(16, 8, 0).any { abs((a shr it and 0xFF) - (b shr it and 0xFF)) > 8 }) {
                    different++
                }
            }
        }
        return different.toDouble() / (first.width * first.height)
    }

    private companion object {
        const val SAME_IMAGE = 0.02
        const val VISIBLE_CHANGE = 0.5
    }
}
