package io.urokhtor.minecraft.containertooltips.gametest

import com.mojang.blaze3d.platform.InputConstants
import io.urokhtor.minecraft.containertooltips.Container
import io.urokhtor.minecraft.containertooltips.CurrentContainerContext
import io.urokhtor.minecraft.containertooltips.configuration.Configuration
import me.shedaniel.autoconfig.AutoConfig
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
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * What the player does and sees in the client game test. Hides the waiting, threading and screenshot handling from the
 * scenarios.
 *
 * Whether the chest's tooltip is visible is decided by comparing screenshots to one taken when the player joined, so
 * there are no reference images to update when Minecraft's visuals change.
 */
@Suppress("UnstableApiUsage")
class TooltipTestPlayer private constructor(
    private val context: ClientGameTestContext,
    private val world: TestSingleplayerContext
) {
    private val configuration = AutoConfig.getConfigHolder(Configuration::class.java).config
    private val position = world.server.computeOnServer<BlockPos, RuntimeException> {
        world.connection.serverPlayer.blockPosition()
    }
    private val chest = position.south(2)
    private val emptyBarrel = position.east(2)

    private lateinit var chestTooltip: BufferedImage
    private var scenario = "join"

    companion object {
        private const val SAME_IMAGE = 0.02
        private const val VISIBLE_CHANGE = 0.5

        /** Prepares the world and records what the chest's tooltip looks like. */
        fun join(context: ClientGameTestContext, world: TestSingleplayerContext): TooltipTestPlayer {
            world.connection.waitForChunksRender()
            return TooltipTestPlayer(context, world).apply {
                placeContainer(chest, Blocks.CHEST, ItemStack(Items.DIAMOND, 3))
                placeContainer(emptyBarrel, Blocks.BARREL, ItemStack.EMPTY)
                world.connection.waitForClientboundPackets()
                recordChestTooltip()
            }
        }
    }

    /** Runs a scenario from a clean starting point and names it in screenshots and failures. */
    fun plays(name: String, scenario: () -> Unit) {
        this.scenario = name
        try {
            configuration.showAutomatically = true
            looksAway()
            scenario()
        } catch (error: Throwable) {
            throw AssertionError("Scenario '$name' failed: ${error.message}", error)
        }
    }

    // Looking around

    fun looksAtChest() {
        context.input.lookAt(chest)
        waitForContents("the chest") { !it.isEmpty() }
    }

    fun looksAtEmptyBarrel() {
        context.input.lookAt(emptyBarrel)
        waitForContents("the empty barrel") { it.isEmpty() }
    }

    fun looksAway() {
        context.input.lookAt(position.above(20))
        waitUntil("the container is cleared") { CurrentContainerContext.get() == null }
    }

    // Configuration and key binding

    fun turnsOffAutomaticTooltip() {
        configuration.showAutomatically = false
    }

    fun holdsTooltipKey() = context.input.holdKey(configuration.showWithKeyCode.keyCode)

    fun releasesTooltipKey() = context.input.releaseKey(configuration.showWithKeyCode.keyCode)

    // Screens

    fun opensChat() {
        context.input.pressKey { it.keyChat }
        context.waitForScreen(ChatScreen::class.java)
    }

    fun opensInventory() {
        context.input.pressKey { it.keyInventory }
        waitForContainerScreen()
    }

    fun opensChest() {
        world.server.runOnServer<RuntimeException> {
            world.connection.serverPlayer.openMenu(containerAt(chest))
        }
        waitForContainerScreen()
    }

    fun opensScreenFromAnotherMod() =
        context.setScreen { object : Screen(Component.literal("Screen from another mod")) {} }

    fun closesScreenWithEscape() {
        context.input.pressKey(InputConstants.KEY_ESCAPE)
        waitForNoScreen()
    }

    fun closesChatWithEnter() {
        context.input.pressKey(InputConstants.KEY_RETURN)
        waitForNoScreen()
    }

    fun hasScreenClosedByAnotherMod() {
        context.runOnClient<RuntimeException> { it.gui.setScreen(null) }
        waitForNoScreen()
    }

    fun hasScreenClosedByServer() {
        world.server.runOnServer<RuntimeException> { world.connection.serverPlayer.closeContainer() }
        waitForNoScreen()
    }

    // What the player gets and sees

    fun receivesContentsOfChest() {
        val items = CurrentContainerContext.get()!!.inventory
        check(items.size == 27) { "Expected 27 slots but got ${items.size}" }
        check(ItemStack.matches(items[0], ItemStack(Items.DIAMOND, 3))) {
            "Expected 3 diamonds in the first slot but got ${items[0]}"
        }
    }

    fun receivesEmptyContents() {
        check(CurrentContainerContext.get()!!.isEmpty()) { "Expected the container to be empty" }
    }

    fun seesChestTooltip() {
        val difference = difference(chestTooltip, captureSlots("chest-tooltip"))
        check(difference < SAME_IMAGE) { "The chest's tooltip is not visible ($difference of the image differs)" }
    }

    /** Only looks at the chest's tooltip: the smaller tooltip of an empty container may be visible. */
    fun seesNoChestTooltip() {
        val difference = difference(chestTooltip, captureSlots("no-chest-tooltip"))
        check(difference > VISIBLE_CHANGE) { "The chest's tooltip is visible ($difference of the image differs)" }
    }

    // Implementation details

    private fun recordChestTooltip() {
        configuration.showAutomatically = true
        looksAtChest()
        chestTooltip = captureSlots("reference")

        configuration.showAutomatically = false
        check(difference(chestTooltip, captureSlots("reference-hidden")) > VISIBLE_CHANGE) {
            "Turning off the automatic tooltip changed nothing: the tooltip either never appears or is always visible"
        }
    }

    private fun placeContainer(position: BlockPos, block: Block, item: ItemStack) {
        world.server.runOnServer<RuntimeException> {
            world.connection.serverLevel.setBlockAndUpdate(position, block.defaultBlockState())
            containerAt(position).setItem(0, item)
        }
    }

    /** Must be called on the server thread. */
    private fun containerAt(position: BlockPos) =
        world.connection.serverLevel.getBlockEntity(position) as BaseContainerBlockEntity

    private fun waitForContents(description: String, predicate: (Container) -> Boolean) =
        waitUntil("the contents of $description arrive") { CurrentContainerContext.get()?.let(predicate) ?: false }

    private fun waitForContainerScreen() {
        context.waitFor { it.gui.screen() is AbstractContainerScreen<*> }
    }

    private fun waitForNoScreen() {
        context.waitFor { it.gui.screen() == null }
    }

    private fun waitUntil(description: String, condition: () -> Boolean) {
        try {
            context.waitFor { condition() }
        } catch (error: AssertionError) {
            throw AssertionError("Timed out waiting until $description", error)
        }
    }

    /** Takes a screenshot and crops it to the inside of the slot grid, where the tooltip covers the world completely. */
    private fun captureSlots(name: String): BufferedImage {
        context.waitTicks(2)
        val image = ImageIO.read(context.takeScreenshot("$scenario-$name").toFile())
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
}
