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
package org.spongepowered.asm.mixin.transformer;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.spongepowered.asm.service.IMixinScope;

/**
 * Composite cache/lookup key pairing an opaque container scope with a class/member name.
 */
final class ScopeKey {
    final IMixinScope scope;
    final String name;

    ScopeKey(IMixinScope scope, String name) {
        this.scope = scope;
        this.name = name;
    }

    /**
     * Look up a value in a scope-keyed map, falling back to the unscoped ({@code null}) entry if needed.
     *
     * @param map target map
     * @param scope active scope handle, or {@code null}
     * @param name class or member name
     * @param <V> value type
     * @return matching value, or {@code null} if absent
     */
    static <V> V getScoped(Map<ScopeKey, V> map, IMixinScope scope, String name) {
        V value = map.get(new ScopeKey(scope, name));
        if (value == null && scope != null) {
            value = map.get(new ScopeKey(null, name));
        }
        return value;
    }

    /**
     * Check whether a scope-keyed set contains {@code (scope, name)} or the unscoped {@code (null, name)}.
     *
     * @param set target set
     * @param scope active scope handle, or {@code null}
     * @param name class or member name
     * @return true if present in {@code scope} or unscoped
     */
    static boolean containsScoped(Set<ScopeKey> set, IMixinScope scope, String name) {
        return set.contains(new ScopeKey(scope, name))
                || (scope != null && set.contains(new ScopeKey(null, name)));
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ScopeKey)) {
            return false;
        }
        ScopeKey other = (ScopeKey)obj;
        return Objects.equals(this.name, other.name) && Objects.equals(this.scope, other.scope);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.scope, this.name);
    }
}
