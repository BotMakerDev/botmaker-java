// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import org.junit.jupiter.api.Test;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.Optional;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StandInsTest {

    /**
     * A plugin's loader holds its own copy of this module (2026-12-12): the SDK's {@code SignIn::twoStepWays} made
     * there is still a stand-in to the host's copy, read by its text and equal to the host's own.
     */
    @Test
    void aStandInOfAnotherCopyIsReadByItsText() throws Exception {
        URL classes = StandIns.class.getProtectionDomain().getCodeSource().getLocation();
        try (URLClassLoader plugin = new URLClassLoader(new URL[] {classes}, ClassLoader.getPlatformClassLoader())) {
            Class<?> theirs = plugin.loadClass(StandIns.class.getName());
            assertNotSame(StandIns.class, theirs);
            Object made = theirs.getMethod("of", Class.class, String.class)
                    .invoke(null, Supplier.class, "SignIn::twoStepWays");

            assertEquals(Optional.of("SignIn::twoStepWays"), StandIns.source(made));
            assertTrue(StandIns.of(Supplier.class, "SignIn::twoStepWays").equals(made));
        }
    }

    @Test
    void anyOtherProxyIsNoStandIn() {
        Object other = java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {Supplier.class}, (proxy, method, args) -> "SignIn::twoStepWays");

        assertTrue(StandIns.source(other).isEmpty());
    }
}
