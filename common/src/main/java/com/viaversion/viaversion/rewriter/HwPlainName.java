/*
 * This file is part of ViaVersion - https://github.com/ViaVersion/ViaVersion
 * Copyright (C) 2016-2026 ViaVersion and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.viaversion.viaversion.rewriter;
import com.viaversion.nbt.tag.*;
import com.viaversion.viaversion.api.protocol.Protocol;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import com.viaversion.viaversion.protocols.v1_20_5to1_21.Protocol1_20_5To1_21;
import com.viaversion.viaversion.protocols.v1_20_5to1_21.rewriter.ComponentRewriter1_21;
import com.viaversion.viaversion.protocols.v1_21to1_21_2.Protocol1_21To1_21_2;
import com.viaversion.viaversion.protocols.v1_21to1_21_2.rewriter.ComponentRewriter1_21_2;
import com.viaversion.viaversion.protocols.v1_21_2to1_21_4.Protocol1_21_2To1_21_4;
import com.viaversion.viaversion.protocols.v1_21_2to1_21_4.rewriter.ComponentRewriter1_21_4;
import com.viaversion.viaversion.protocols.v1_21_4to1_21_5.Protocol1_21_4To1_21_5;
import com.viaversion.viaversion.protocols.v1_21_4to1_21_5.rewriter.ComponentRewriter1_21_5;
import com.viaversion.viaversion.protocols.v1_21_5to1_21_6.Protocol1_21_5To1_21_6;
import com.viaversion.viaversion.rewriter.text.NBTComponentRewriter;
import com.viaversion.viaversion.protocols.v1_21_7to1_21_9.Protocol1_21_7To1_21_9;
import com.viaversion.viaversion.protocols.v1_21_7to1_21_9.rewriter.ComponentRewriter1_21_9;
import com.viaversion.viaversion.protocols.v1_21_9to1_21_11.Protocol1_21_9To1_21_11;
import com.viaversion.viaversion.protocols.v1_21_9to1_21_11.rewriter.ComponentRewriter1_21_11;

/**
 * The pinned protocol classes only rewrite translations, interactive components
 * and sprites. Always run their normal processTag. The snapshot is used only
 * for comparison and restoration when their output differs. No cross-call state.
 */
final class HwPlainName {
    private static final VarHandle ENTRIES;
    static {
        VarHandle entries = null;
        try {
            // CompoundTag.getValue creates a map for empty tags. Do not call it.
            var lookup = MethodHandles.privateLookupIn(CompoundTag.class, MethodHandles.lookup());
            entries = lookup.findVarHandle(CompoundTag.class, "value", Map.class);
        } catch (ReflectiveOperationException | SecurityException ignored) { }
        ENTRIES = entries;
    }
    private HwPlainName() {}

    static Tag backup(Tag tag, Protocol<?, ?, ?, ?> protocol) {
        return ENTRIES != null && known(protocol) && plain(tag, 0, 256) >= 0 ? tag : tag.copy();
    }

    private static boolean known(Protocol<?, ?, ?, ?> protocol) {
        // All seven protocols are final, with trivial accessors and final rewriters.
        // Do not call methods on third-party protocol objects.
        if (protocol instanceof Protocol1_20_5To1_21 p) return p.getComponentRewriter() != null && p.getComponentRewriter().getClass() == ComponentRewriter1_21.class;
        if (protocol instanceof Protocol1_21To1_21_2 p) return p.getComponentRewriter() != null && p.getComponentRewriter().getClass() == ComponentRewriter1_21_2.class;
        if (protocol instanceof Protocol1_21_2To1_21_4 p) return p.getComponentRewriter() != null && p.getComponentRewriter().getClass() == ComponentRewriter1_21_4.class;
        if (protocol instanceof Protocol1_21_4To1_21_5 p) return p.getComponentRewriter() != null && p.getComponentRewriter().getClass() == ComponentRewriter1_21_5.class;
        if (protocol instanceof Protocol1_21_5To1_21_6 p) return p.getComponentRewriter() != null && p.getComponentRewriter().getClass() == NBTComponentRewriter.class;
        if (protocol instanceof Protocol1_21_7To1_21_9 p) return p.getComponentRewriter() != null && p.getComponentRewriter().getClass() == ComponentRewriter1_21_9.class;
        if (protocol instanceof Protocol1_21_9To1_21_11 p) return p.getComponentRewriter() != null && p.getComponentRewriter().getClass() == ComponentRewriter1_21_11.class;
        return false;
    }

    private static int plain(Object tag, int depth, int left) {
        if (left <= 0 || depth >= 18 || tag == null) return -1;
        --left;
        if (tag.getClass() == StringTag.class) return left;
        if (tag.getClass() == ListTag.class) {
            var list = (ListTag<?>)tag;
            var elements = list.getValue();
            if (elements == null || elements.getClass() != ArrayList.class) return -1;
            var type = list.getElementType();
            if (type != CompoundTag.class && type != StringTag.class) return -1;
            int n = elements.size();
            if (n > left) return -1;
            for (int i = 0; i < n; ++i) {
                Object item = ((java.util.List<?>)elements).get(i);
                if (item == null || item.getClass() != type) return -1;
                left = plain(item, depth + 1, left);
                if (left < 0) return -1;
            }
            return left;
        }
        if (tag.getClass() != CompoundTag.class) return -1;
        Map<?,?> value = (Map<?,?>)ENTRIES.get((CompoundTag)tag);
        if (value == null || value.getClass() != LinkedHashMap.class || value.size() > 11) return -1;
        Object extra = null;
        // Walk entries. A get() probe can reorder an access-ordered map.
        for (var entry : value.entrySet()) {
            if (!(entry.getKey() instanceof String key)) return -1;
            Object child = entry.getValue();
            if (child == null) return -1;
            switch (key) {
                case "text", "color", "font", "insertion" -> {
                    if (child.getClass() != StringTag.class) return -1;
                }
                case "type" -> {
                    if (child.getClass() != StringTag.class || !"text".equals(((StringTag)child).getValue())) return -1;
                }
                case "bold", "italic", "obfuscated", "strikethrough", "underlined" -> {
                    if (child.getClass() != ByteTag.class) return -1;
                }
                case "extra" -> {
                    if (child.getClass() != ListTag.class) return -1;
                    extra = child;
                }
                default -> { return -1; }
            }
        }
        // Reject unknown sibling fields before descending into a large extra list.
        return extra == null ? left : plain(extra, depth + 1, left);
    }
}
