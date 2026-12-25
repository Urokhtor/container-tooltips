package io.urokhtor.minecraft.containertooltips.gametest

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext

/**
 * Plays through the mod in a real client. Starting the client and creating a world is slow, so all scenarios share one
 * world. They do not depend on each other: each one starts with the default configuration, no screen open and the player
 * looking at nothing.
 */
@Suppress("UnstableApiUsage")
class ContainerTooltipClientGameTest : FabricClientGameTest {

    private val scenarios = listOf(
        ::showsContentsOfChest,
        ::showsTooltipOnlyWhileKeyIsHeld,
        ::hidesTooltipWhileChatIsOpen,
        ::showsTooltipAfterChatIsClosedWithEnter,
        ::showsTooltipAfterInventoryIsClosed,
        ::showsTooltipAfterAnotherModClosesItsScreen,
        ::showsTooltipAfterServerClosesScreen,
        ::showsEmptyContainer,
        ::clearsTooltipWhenLookingAway
    )

    override fun runTest(context: ClientGameTestContext) {
        context.worldBuilder().create().use { world ->
            val player = TooltipTestPlayer.join(context, world)
            scenarios.forEach { scenario ->
                player.plays(scenario.name) { scenario(player) }
            }
        }
    }

    private fun showsContentsOfChest(player: TooltipTestPlayer) {
        player.looksAtChest()

        player.receivesContentsOfChest()
        player.seesChestTooltip()
    }

    private fun showsTooltipOnlyWhileKeyIsHeld(player: TooltipTestPlayer) {
        player.turnsOffAutomaticTooltip()
        player.looksAtChest()
        player.seesNoChestTooltip()

        player.holdsTooltipKey()
        player.seesChestTooltip()

        player.releasesTooltipKey()
        player.seesNoChestTooltip()
    }

    private fun hidesTooltipWhileChatIsOpen(player: TooltipTestPlayer) {
        player.looksAtChest()

        player.opensChat()
        player.seesNoChestTooltip()

        player.closesScreenWithEscape()
        player.seesChestTooltip()
    }

    /** Enter closes the chat through a different code path than Escape. */
    private fun showsTooltipAfterChatIsClosedWithEnter(player: TooltipTestPlayer) {
        player.looksAtChest()

        player.opensChat()
        player.closesChatWithEnter()
        player.seesChestTooltip()
    }

    private fun showsTooltipAfterInventoryIsClosed(player: TooltipTestPlayer) {
        player.looksAtChest()

        player.opensInventory()
        player.closesScreenWithEscape()
        player.seesChestTooltip()
    }

    /** Some mods, such as ItemSwapper, close their screens without calling onClose. */
    private fun showsTooltipAfterAnotherModClosesItsScreen(player: TooltipTestPlayer) {
        player.looksAtChest()

        player.opensScreenFromAnotherMod()
        player.seesNoChestTooltip()

        player.hasScreenClosedByAnotherMod()
        player.seesChestTooltip()
    }

    /** This happens for example when an open container is broken. */
    private fun showsTooltipAfterServerClosesScreen(player: TooltipTestPlayer) {
        player.looksAtChest()

        player.opensChest()
        player.hasScreenClosedByServer()
        player.seesChestTooltip()
    }

    private fun showsEmptyContainer(player: TooltipTestPlayer) {
        player.looksAtEmptyBarrel()

        player.receivesEmptyContents()
        player.seesNoChestTooltip()
    }

    private fun clearsTooltipWhenLookingAway(player: TooltipTestPlayer) {
        player.looksAtChest()
        player.seesChestTooltip()

        player.looksAway()
        player.seesNoChestTooltip()
    }
}
