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
package com.viaversion.viaversion.common.type;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.DataItem;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.common.PlatformTestBase;
import com.viaversion.viaversion.connection.UserConnectionImpl;
import com.viaversion.viaversion.protocols.v1_20_3to1_20_5.Protocol1_20_3To1_20_5;
import com.viaversion.viaversion.protocols.v1_20_3to1_20_5.rewriter.ItemTextCache;
import com.viaversion.viaversion.util.ComponentUtil;
import com.viaversion.viaversion.util.SerializerVersion;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ItemTextCacheTest extends PlatformTestBase {
    private static final SerializerVersion VERSION = SerializerVersion.V1_20_3;
    private static final String LABEL = """
        {"text":"§bSword ✧","color":"gold","extra":[{"text":" +3","bold":true}]}""";

    @Test
    void isolatesNameLoreAndFilteredPagesAcrossConnections() {
        final CompoundTag tag = new CompoundTag();
        final CompoundTag display = new CompoundTag();
        display.putString("Name", LABEL);
        display.put("Lore", new ListTag<>(List.of(new StringTag(LABEL), new StringTag(LABEL))));
        tag.put("display", display);
        tag.putString("title", "Test");
        tag.putString("author", "Author");
        tag.put("pages", new ListTag<>(List.of(new StringTag(LABEL))));
        final CompoundTag filtered = new CompoundTag();
        filtered.putString("0", LABEL);
        tag.put("filtered_pages", filtered);

        final Tag expected = ComponentUtil.jsonStringToTag(LABEL, VERSION, VERSION);
        for (int i = 0; i < 3; i++) {
            final Item item = convert("written_book", tag.copy());
            final Tag name = item.dataContainer().get(StructuredDataKey.CUSTOM_NAME);
            final Tag[] lore = item.dataContainer().get(StructuredDataKey.LORE);
            final var page = item.dataContainer().get(StructuredDataKey.WRITTEN_BOOK_CONTENT).pages()[0];
            for (final Tag field : List.of(name, lore[0], lore[1], page.raw(), page.filtered())) {
                Assertions.assertEquals(expected, field);
                // Include nested edits so a shallow copy would affect the next field.
                final CompoundTag label = (CompoundTag) field;
                label.getListTag("extra", CompoundTag.class).get(0).getStringTag("text").setValue("edited");
                label.putString("color", "red");
            }
        }
    }

    @Test
    void handlesHoverItemsOnEveryConversion() {
        final String hover = """
            {"text":"Preview","hoverEvent":{"action":"show_item","contents":{"id":"minecraft:stone","tag":"{Damage:3}"}}}""";
        final CompoundTag display = new CompoundTag();
        display.putString("Name", hover);
        final CompoundTag tag = new CompoundTag();
        tag.put("display", display);
        for (int i = 0; i < 4; i++) {
            final Item item = convert("stone", tag.copy());
            final CompoundTag name = (CompoundTag) item.dataContainer().get(StructuredDataKey.CUSTOM_NAME);
            final CompoundTag contents = name.getCompoundTag("hoverEvent").getCompoundTag("contents");
            Assertions.assertFalse(contents.contains("tag"));
            final CompoundTag components = contents.getCompoundTag("components");
            Assertions.assertEquals(3, components.getInt(StructuredDataKey.DAMAGE.identifier()));
            components.clear();
        }
    }

    @Test
    void respectsLoreLimitAndInvalidComponentFallbacks() {
        final String invalid = "{\"text\":";
        final ListTag<StringTag> lore = new ListTag<>(StringTag.class);
        for (int i = 0; i < 256; i++) {
            lore.add(new StringTag(LABEL));
        }
        lore.add(new StringTag(invalid));
        final CompoundTag display = new CompoundTag();
        display.putString("Name", invalid);
        display.put("Lore", lore);
        final CompoundTag tag = new CompoundTag();
        tag.put("display", display);
        tag.putString("title", "Test");
        tag.putString("author", "Author");
        tag.put("pages", new ListTag<>(List.of(new StringTag(invalid), new StringTag(LABEL))));

        final var data = convert("written_book", tag.copy()).dataContainer();
        Assertions.assertNull(data.get(StructuredDataKey.CUSTOM_NAME));
        Assertions.assertEquals(256, data.get(StructuredDataKey.LORE).length);
        final var pages = data.get(StructuredDataKey.WRITTEN_BOOK_CONTENT).pages();
        Assertions.assertEquals(1, pages.length);
        Assertions.assertEquals(invalid, ((CompoundTag) pages[0].raw()).getString("text"));

        lore.get(255).setValue(invalid);
        Assertions.assertNull(convert("stone", tag).dataContainer().get(StructuredDataKey.LORE));
    }

    @Test
    void preservesSerializerBehaviorAtLengthAndDepthLimits() {
        final String nested = "{\"text\":\"parent\",\"extra\":[";
        final String leaf = "{\"text\":\"leaf\",\"bold\":true}";
        for (final String json : List.of(
            "\"" + "x".repeat(1022) + "\"", "\"" + "x".repeat(1023) + "\"",
            nested.repeat(6) + leaf + "]}".repeat(6), nested.repeat(7) + leaf + "]}".repeat(7),
            "{\"translate\":\"item.minecraft.apple\",\"with\":[\"a\"]}",
            "{\"text\":\"page\",\"clickEvent\":{\"action\":\"change_page\",\"value\":\"3\"}}",
            "{\"text\":\"hint\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":\"hello\"}}"
        )) {
            final Tag expected = ComponentUtil.jsonStringToTag(json, VERSION, VERSION);
            for (int i = 0; i < 4; i++) {
                final Tag actual = ItemTextCache.parse(json, VERSION, VERSION);
                Assertions.assertEquals(expected, actual, json);
                if (actual instanceof final StringTag text) {
                    text.setValue("edited");
                } else if (actual instanceof final CompoundTag compound) {
                    compound.clear();
                }
            }
        }
    }

    @Test
    void preservesNullErrorsAndOtherSerializerVersions() {
        Assertions.assertNull(ItemTextCache.parse(null, VERSION, VERSION));
        final String invalid = "{\"text\":";
        final RuntimeException error = Assertions.assertThrows(RuntimeException.class,
            () -> ComponentUtil.jsonStringToTag(invalid, VERSION, VERSION));
        for (int i = 0; i < 3; i++) {
            Assertions.assertThrowsExactly(error.getClass(), () -> ItemTextCache.parse(invalid, VERSION, VERSION));
            final CompoundTag parsed = (CompoundTag) ItemTextCache.parse(LABEL, VERSION, VERSION);
            Assertions.assertEquals(ComponentUtil.jsonStringToTag(LABEL, VERSION, VERSION), parsed);
            parsed.clear();
        }
        // A warmed 1.20.3 entry must never bypass the target serializer.
        Assertions.assertThrows(IllegalStateException.class, () -> ItemTextCache.parse(LABEL, VERSION, SerializerVersion.V1_19_4));
        Assertions.assertEquals(ComponentUtil.jsonStringToTag(LABEL, VERSION, SerializerVersion.V1_20_5),
            ItemTextCache.parse(LABEL, VERSION, SerializerVersion.V1_20_5));
    }

    @Test
    void isolatesConcurrentCallersWithCollidingKeys() throws Exception {
        final String first = "{\"text\":\"Aa\",\"bold\":true}";
        final String second = "{\"text\":\"BB\",\"bold\":true}";
        Assertions.assertEquals(first.hashCode(), second.hashCode());
        final Callable<Void> task = () -> {
            for (int i = 0; i < 80; i++) {
                final boolean a = (i / 4) % 2 == 0;
                final CompoundTag tag = (CompoundTag) ItemTextCache.parse(a ? first : second, VERSION, VERSION);
                Assertions.assertEquals(a ? "Aa" : "BB", tag.getString("text"));
                tag.getStringTag("text").setValue("local edit");
            }
            return null;
        };
        final var executor = Executors.newFixedThreadPool(4);
        try {
            for (final var future : executor.invokeAll(List.of(task, task, task, task))) {
                future.get();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private static Item convert(final String identifier, final CompoundTag tag) {
        final Protocol1_20_3To1_20_5 protocol = Via.getManager().getProtocolManager().getProtocol(Protocol1_20_3To1_20_5.class);
        final UserConnectionImpl connection = new UserConnectionImpl(null);
        connection.getProtocolInfo().setProtocolVersion(ProtocolVersion.v1_20_5);
        connection.getProtocolInfo().setServerProtocolVersion(ProtocolVersion.v1_20_3);
        protocol.init(connection);
        final int id = protocol.getMappingData().getFullItemMappings().id(identifier);
        Assertions.assertTrue(id > 0);
        return protocol.getItemRewriter().toStructuredItem(connection, new DataItem(id, (byte) 1, tag));
    }
}
