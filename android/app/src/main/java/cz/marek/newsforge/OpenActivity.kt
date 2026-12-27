package cz.marek.newsforge

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.IBinder

/** Neviditelná obrazovka: z widgetu nebo oznámení otevře článek a označí ho jako přečtený. */
class OpenActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val i = intent
        val link = i.data?.toString().orEmpty()
        if (link.startsWith("https://") || link.startsWith("http://")) {
            i.getStringExtra("id")?.let { Store.put("read:$it", listOf(i.getStringExtra("t").orEmpty(), i.getStringExtra("k").orEmpty(), i.getStringExtra("s").orEmpty())) }
            page(this, link)
        } else startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    companion object {
        fun fill(a: Article): Intent = Intent().setData(Uri.parse(a.link)).putExtra("id", a.id).putExtra("t", a.title).putExtra("k", a.cat).putExtra("s", a.src)
        fun intent(a: Article): Intent = fill(a).setClass(App.ctx, OpenActivity::class.java)

        /** Článek v rychlém okně prohlížeče (Custom Tab), nebo přímo v prohlížeči. */
        fun page(c: Context, url: String) {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            if (Store.get("mob:tabs", true)) i.putExtras(Bundle().apply {
                putBinder("android.support.customtabs.extra.SESSION", null as IBinder?)
                putInt("android.support.customtabs.extra.TOOLBAR_COLOR", 0xFF11151A.toInt())
                putInt("android.support.customtabs.extra.TITLE_VISIBILITY", 1)
            })
            if (c !is Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { c.startActivity(i) } catch (_: ActivityNotFoundException) { Msg.show("V telefonu není žádný prohlížeč.") }
        }

        fun article(c: Context, a: Article) { News.markRead(a); page(c, a.link) }
    }
}
