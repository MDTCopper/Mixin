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
 * Pairs an in-memory mixin configuration JSON string with the {@link IMixinScope}
 * that provides it, allowing configurations to be registered directly without
 * synthetic resource URIs.
 */
public final class MixinConfigEntry {

    /**
     * Optional explicit configuration name; when {@code null} or empty, a name is derived
     * from the target and source scope names.
     */
    public final String name;

    /**
     * Source scope that provides this mixin configuration (may be {@code null})
     */
    public final IMixinScope source;

    /**
     * Raw mixin configuration JSON string
     */
    public final String config;

    /**
     * Create a config entry with an auto-derived name.
     *
     * @param source source scope providing this config, or {@code null}
     * @param config raw mixin configuration JSON
     */
    public MixinConfigEntry(IMixinScope source, String config) {
        this(null, source, config);
    }

    /**
     * Create a config entry with an explicit name.
     *
     * @param name explicit config name, or {@code null} to auto-derive
     * @param source source scope providing this config, or {@code null}
     * @param config raw mixin configuration JSON
     */
    public MixinConfigEntry(String name, IMixinScope source, String config) {
        this.name = name;
        this.source = source;
        this.config = config;
    }

}
