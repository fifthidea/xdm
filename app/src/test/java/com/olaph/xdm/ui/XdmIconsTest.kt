package com.olaph.xdm.ui

import androidx.compose.ui.graphics.vector.ImageVector
import org.junit.Assert.assertTrue
import org.junit.Test

class XdmIconsTest {
    @Test fun everyIconVectorParsesAndBuildsWithoutError() {
        val getters = XdmIcons::class.java.declaredMethods.filter {
            it.name.startsWith("get") && it.parameterCount == 0 && it.returnType == ImageVector::class.java
        }
        assertTrue("expected at least 50 icons, got ${getters.size}", getters.size >= 50)
        for (m in getters) {
            val vec = m.invoke(XdmIcons) as ImageVector
            assertTrue("icon ${m.name} has empty root", vec.root.size > 0)
        }
    }
}
