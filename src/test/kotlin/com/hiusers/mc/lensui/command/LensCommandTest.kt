package com.hiusers.mc.lensui.command

import kotlin.test.*

class LensCommandTest {
    @Test fun rootHelpAndInvalidArgumentsDoNotOpenScreens() {
        for (args in listOf(emptyArray(), arrayOf("help"), arrayOf("open"), arrayOf("open", " "), arrayOf("default"), arrayOf("open", "one", "two"),
            arrayOf("shop:home"), arrayOf("reload", "one", "two"), arrayOf("export"), arrayOf("packs", "shop"))) {
            assertEquals(LensCommand.Help, LensCommand.parse(args))
        }
    }

    @Test fun onlyExplicitOpenResolvesANamedScreen() {
        assertEquals(LensCommand.Open("profile:main"), LensCommand.parse(arrayOf("open", "profile:main")))
        assertEquals(LensCommand.Open("kether"), LensCommand.parse(arrayOf("OPEN", "kether")))
        assertEquals(LensCommand.Open("shop:home"), LensCommand.parse(arrayOf("open", "shop:home")))
        assertEquals(LensCommand.Close, LensCommand.parse(arrayOf("close")))
        assertEquals(LensCommand.Reload(), LensCommand.parse(arrayOf("reload")))
        assertEquals(LensCommand.Reload("shop"), LensCommand.parse(arrayOf("reload", "shop")))
        assertEquals(LensCommand.Packs, LensCommand.parse(arrayOf("packs")))
        assertEquals(LensCommand.Export("shop"), LensCommand.parse(arrayOf("export", "shop")))
        assertEquals(LensCommand.Stats, LensCommand.parse(arrayOf("stats")))
    }

    @Test fun helpUsesTheEnteredAliasAndHidesAdminCommandsFromPlayers() {
        for (label in listOf("lensui", "lens")) {
            val player = LensCommand.help(label, false)
            assertTrue(player.any { it.startsWith("/$label open") })
            assertTrue(listOf("reload", "stats", "packs", "export").none { command ->
                player.any { it.startsWith("/$label $command") }
            })
            val admin = LensCommand.help(label, true)
            assertTrue(admin.any { it.startsWith("/$label reload") })
            assertTrue(admin.any { it.startsWith("/$label stats") })
            assertTrue(admin.any { it.startsWith("/$label packs") })
            assertTrue(admin.any { it.startsWith("/$label export") })
        }
    }

    @Test fun completionUsesPublishedIdsAndRestrictsManagementToAdmins() {
        val screens = setOf("profile:main", "shop:home", "shop:cart")
        val packs = setOf("shop", "common")
        fun complete(admin: Boolean, vararg args: String) = LensCommand.complete(args, admin, screens, packs)
        assertEquals(listOf("shop:cart", "shop:home"), complete(false, "OPEN", "shop:"))
        assertEquals(listOf("shop"), complete(true, "reload", "s"))
        assertEquals(listOf("common", "shop"), complete(true, "export", ""))
        assertEquals(listOf("close", "help", "open"), complete(false, ""))
        assertTrue(complete(false, "reload", "").isEmpty())
        assertTrue(complete(false, "export", "").isEmpty())
    }
}
