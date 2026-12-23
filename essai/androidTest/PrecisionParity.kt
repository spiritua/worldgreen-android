package com.worldgreen.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.worldgreen.app.domain.IdMode
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Chaîne complète sur l'appareil (décodage, préparation, LiteRT de l'appli, têtes) : comparée ensuite au calcul en Python. */
@RunWith(AndroidJUnit4::class)
class PrecisionParity {
    @Test fun run() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as WorldGreenApp
        val c = app.container
        assertTrue("pack absent : ${c.precision.state.value} ${c.precision.limit}", c.precise.usable)
        val dir = File(app.filesDir, "parite")
        File(dir, "sortie.tsv").printWriter().use { out ->
            for (f in dir.listFiles { x -> x.name.endsWith(".jpg") }!!.sorted()) {
                val q = c.classifier.classify(listOf(f), IdMode.PLANT, emptySet()) { error("sans lieu") }.last()
                val t = System.nanoTime(); val r = c.precise.read(listOf(f), q.byPhoto); val ms = (System.nanoTime() - t) / 1_000_000
                val t2 = System.nanoTime(); val w = c.classifier.rank(r, emptySet()) { error("sans lieu") }.plants.first(); val ms2 = (System.nanoTime() - t2) / 1_000_000
                val p = r.probabilities; val i = p.indices.maxBy { p[it] }; val b = q.byPhoto[0]; val j = b.indices.maxBy { b[it] }
                out.println(listOf(f.nameWithoutExtension, i, p[i], j, b[j], r.kinds[0], ms, w.first.key, w.second, ms2).joinToString("\t")); out.flush()
            }
        }
        c.precise.close()
    }
}
