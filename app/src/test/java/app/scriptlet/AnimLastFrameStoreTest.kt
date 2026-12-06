package app.scriptlet

import app.scriptlet.widget.AnimLastFrameStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AnimLastFrameStoreTest {

    @get:Rule val folder = TemporaryFolder()

    private val image = byteArrayOf(1, 10, 2, 10, 3)

    @Test
    fun returnsTheSavedPictureOnlyForTheSameScript() {
        val dir = folder.newFolder()
        AnimLastFrameStore(dir).save(7, "a", "code", image)

        val store = AnimLastFrameStore(dir)
        assertArrayEquals(image, store.load(7, "a", "code"))
        assertNull(store.load(7, "a", "edited"))
        assertNull(store.load(7, "b", "code"))
        assertNull(store.load(8, "a", "code"))
    }

    @Test
    fun removedWidgetForgetsItsPicture() {
        val store = AnimLastFrameStore(folder.newFolder())
        store.save(7, "a", "code", image)
        store.remove(7)
        assertNull(store.load(7, "a", "code"))
    }
}
