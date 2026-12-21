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
package org.spongepowered.asm.mixin.transformer.ext.extensions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;

import org.junit.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.util.Locals;

/**
 * Unit tests for {@link ExtensionLVTCleaner}.
 */
public class ExtensionLVTCleanerTest {

    @Test
    public void testRemovesSyntheticAndInvalidLvtEntries() {
        ClassNode classNode = new ClassNode();
        classNode.name = "com/example/TestTarget";

        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, "foo", "()V", null, null);
        LabelNode start = new LabelNode();
        LabelNode mid = new LabelNode();
        LabelNode end = new LabelNode();
        LabelNode orphan = new LabelNode();

        method.instructions.add(start);
        method.instructions.add(new InsnNode(Opcodes.NOP));
        method.instructions.add(mid);
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.instructions.add(end);

        method.localVariables = new ArrayList<LocalVariableNode>();
        LocalVariableNode valid = new LocalVariableNode("valid", "I", null, start, end, 1);
        LocalVariableNode validSameLabel = new LocalVariableNode("sameLabel", "I", null, mid, mid, 2);
        LocalVariableNode synthetic = new Locals.SyntheticLocalVariableNode("synth", "I", null, start, end, 3);
        LocalVariableNode inverted = new LocalVariableNode("inverted", "I", null, end, start, 4);
        LocalVariableNode missingStart = new LocalVariableNode("missingStart", "I", null, orphan, end, 5);
        LocalVariableNode missingEnd = new LocalVariableNode("missingEnd", "I", null, start, orphan, 6);
        LocalVariableNode nullStart = new LocalVariableNode("nullStart", "I", null, null, end, 7);
        LocalVariableNode nullEnd = new LocalVariableNode("nullEnd", "I", null, start, null, 8);

        method.localVariables.add(valid);
        method.localVariables.add(validSameLabel);
        method.localVariables.add(synthetic);
        method.localVariables.add(inverted);
        method.localVariables.add(missingStart);
        method.localVariables.add(missingEnd);
        method.localVariables.add(nullStart);
        method.localVariables.add(nullEnd);

        classNode.methods.add(method);

        ExtensionLVTCleaner cleaner = new ExtensionLVTCleaner();
        assertTrue(cleaner.checkActive(null));
        cleaner.export(null, classNode.name, false, classNode);

        assertEquals(2, method.localVariables.size());
        assertEquals("valid", method.localVariables.get(0).name);
        assertEquals("sameLabel", method.localVariables.get(1).name);
    }

}
