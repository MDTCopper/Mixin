/*
 * This file is part of Mixin, licensed under the MIT License (MIT).
 *
 * Copyright (c) SpongePowered <https://www.spongepowered.org>
 * Copyright (c) contributors
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package org.spongepowered.asm.service;

/**
 * Thread-local active container scope stack for multi-container single-engine operation.
 * A {@code null} scope represents a flat classpath with no container isolation.
 */
public final class MixinScope {

    private static final ThreadLocal<Object> activeScope = new ThreadLocal<Object>();

    private MixinScope() {
    }

    /**
     * Returns the current thread's active root scope handle, or {@code null} if unscoped.
     *
     * @return current root scope handle, or {@code null}
     */
    public static Object get() {
        return MixinScope.activeScope.get();
    }

    /**
     * Pushes a temporary root scope for the current thread, returning the previous scope handle.
     *
     * @param scope new root scope handle to activate, or {@code null}
     * @return previous root scope handle
     */
    public static Object push(Object scope) {
        Object previous = MixinScope.activeScope.get();
        if (scope == null) {
            MixinScope.activeScope.remove();
        } else {
            MixinScope.activeScope.set(scope);
        }
        return previous;
    }

    /**
     * Restores the root scope returned by {@link #push(Object)}.
     *
     * @param previousScope previous root scope handle to restore
     */
    public static void pop(Object previousScope) {
        if (previousScope == null) {
            MixinScope.activeScope.remove();
        } else {
            MixinScope.activeScope.set(previousScope);
        }
    }

}
