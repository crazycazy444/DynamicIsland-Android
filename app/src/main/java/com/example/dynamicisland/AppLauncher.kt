package com.example.dynamicisland

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache

class Fav(val pkg: String, var cat: String)

/**
 * Quick app launcher. Favourites are chosen in Modules > App launcher. "Recent" shows apps you opened
 * from the island or that came to the front while the island ran (kept in memory only).
 * It only sees apps that have a launcher icon, through the <queries> entry in the manifest, so it does not
 * need the broad "see all apps" permission.
 */
object AppLauncher {

    val CATEGORIES = listOf("Favourites", "Work", "Social", "Media", "Tools")
    const val PER_PAGE = 4

    private val icons = LruCache<String, Bitmap>(24)
    private val recents = ArrayList<String>()

    fun loadFavs(p: SharedPreferences): MutableList<Fav> {
        val out = ArrayList<Fav>()
        val raw = p.getString("favs", "") ?: ""
        for (part in raw.split(';')) {
            if (part.isBlank()) continue
            val bits = part.split('|')
            out.add(Fav(bits[0], bits.getOrNull(1)?.takeIf { it in CATEGORIES } ?: CATEGORIES[0]))
        }
        return out
    }

    fun saveFavs(p: SharedPreferences, favs: List<Fav>) {
        p.edit().putString("favs", favs.joinToString(";") { "${it.pkg}|${it.cat}" }).apply()
    }

    fun noteUsed(pkg: String) {
        recents.remove(pkg)
        recents.add(0, pkg)
        while (recents.size > 8) recents.removeAt(recents.size - 1)
    }

    fun recent(): List<String> = recents.toList()

    /** Categories that have at least one app, plus "Recent" if there is any. */
    fun pages(favs: List<Fav>): List<String> {
        val l = ArrayList<String>()
        for (c in CATEGORIES) if (favs.any { it.cat == c }) l.add(c)
        if (recents.isNotEmpty()) l.add("Recent")
        return l
    }

    fun iconFor(ctx: Context, pkg: String): Bitmap? {
        icons.get(pkg)?.let { return it }
        return try {
            val d = ctx.packageManager.getApplicationIcon(pkg)
            val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, 96, 96)
            d.draw(Canvas(b))
            icons.put(pkg, b)
            b
        } catch (e: Exception) {
            null
        }
    }

    fun launch(ctx: Context, pkg: String): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(i)
            noteUsed(pkg)
            true
        } catch (e: Exception) {
            false
        }
    }

    /** The launcher card for page [page] (an index into [pages]). [onNext] cycles pages. */
    fun item(ctx: Context, favs: List<Fav>, page: Int, onNext: () -> Unit, onLaunched: () -> Unit, onSetup: () -> Unit): Item {
        val pg = pages(favs)
        if (pg.isEmpty()) {
            return Item(
                Kind.LAUNCHER, "App launcher", "Pick favourite apps in Modules",
                key = "launcher", compact = "Apps", iconId = Ic.GRID,
                buttons = listOf(Btn("Choose apps") { onSetup() })
            )
        }
        val name = pg[page % pg.size]
        val pkgs = if (name == "Recent") recent() else favs.filter { it.cat == name }.map { it.pkg }
        val buttons = ArrayList<Btn>()
        if (pg.size > 1) buttons.add(Btn(name.take(7)) { onNext() })
        for (pkg in pkgs.take(if (pg.size > 1) PER_PAGE else PER_PAGE + 1)) {
            buttons.add(Btn(label = pkg, icon = iconFor(ctx, pkg)) {
                if (launch(ctx, pkg)) onLaunched()
            })
        }
        return Item(
            Kind.LAUNCHER, name, if (pkgs.isEmpty()) "Nothing here yet" else "Tap an app to open it",
            key = "launcher:$name", compact = "Apps · $name", iconId = Ic.GRID, buttons = buttons
        )
    }
}
