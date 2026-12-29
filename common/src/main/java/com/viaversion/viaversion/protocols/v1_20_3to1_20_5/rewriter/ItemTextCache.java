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
package com.viaversion.viaversion.protocols.v1_20_3to1_20_5.rewriter;

import com.viaversion.nbt.tag.ByteTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.util.ComponentUtil;
import com.viaversion.viaversion.util.SerializerVersion;
import java.util.concurrent.atomic.AtomicReferenceArray;

public final class ItemTextCache {
    private static final int CAPACITY = 1024;
    private static final int MAX_CHARS = 1024;
    private static final AtomicReferenceArray<Entry> slots = new AtomicReferenceArray<>(CAPACITY);

    private record Entry(String json, Tag template) {}

    private ItemTextCache() {}

    public static Tag parse(String json, SerializerVersion from, SerializerVersion to) {
        if (json == null || json.length() > MAX_CHARS ||
                from != SerializerVersion.V1_20_3 || to != SerializerVersion.V1_20_3) {
            return ComponentUtil.jsonStringToTag(json, from, to);
        }
        int hash = json.hashCode();
        int index = (hash ^ (hash >>> 16)) & (CAPACITY - 1);
        Entry entry = slots.get(index);
        boolean repeat = entry != null && json.equals(entry.json());
        if (repeat && entry.template() != null) {
            return entry.template().copy();
        }
        Tag parsed = ComponentUtil.jsonStringToTag(json, from, to);
        if (parsed != null) {
            if (!repeat) {
                slots.set(index, new Entry(json, null));
            } else if (isLiteral(parsed, 0)) {
                // The caller rewrites the returned tree for the current connection.
                // No object handed to it is ever used as a shared template.
                slots.set(index, new Entry(json, parsed.copy()));
            }
        }
        return parsed;
    }

    private static boolean isLiteral(Tag tag, int depth) {
        if (depth > 12) return false;
        if (tag instanceof StringTag) return true;
        if (tag instanceof ListTag<?> list) {
            for (Tag child : list) if (!isLiteral(child, depth + 1)) return false;
            return true;
        }
        if (!(tag instanceof CompoundTag compound) || !(compound.get("text") instanceof StringTag)) return false;
        for (var field : compound) {
            Tag value = field.getValue();
            switch (field.getKey()) {
                case "text", "color", "font" -> { if (!(value instanceof StringTag)) return false; }
                case "bold", "italic", "underlined", "strikethrough", "obfuscated" -> {
                    if (!(value instanceof ByteTag)) return false;
                }
                case "extra" -> { if (!isLiteral(value, depth + 1)) return false; }
                default -> { return false; }
            }
        }
        return true;
    }
}
