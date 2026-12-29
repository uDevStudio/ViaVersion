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

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.protocol.Protocol;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.common.PlatformTestBase;
import com.viaversion.viaversion.connection.UserConnectionImpl;
import com.viaversion.viaversion.protocols.v1_20_5to1_21.Protocol1_20_5To1_21;
import com.viaversion.viaversion.protocols.v1_21_2to1_21_4.Protocol1_21_2To1_21_4;
import com.viaversion.viaversion.protocols.v1_21_4to1_21_5.Protocol1_21_4To1_21_5;
import com.viaversion.viaversion.protocols.v1_21_5to1_21_6.Protocol1_21_5To1_21_6;
import com.viaversion.viaversion.protocols.v1_21_6to1_21_7.Protocol1_21_6To1_21_7;
import com.viaversion.viaversion.protocols.v1_21_7to1_21_9.Protocol1_21_7To1_21_9;
import com.viaversion.viaversion.protocols.v1_21_9to1_21_11.Protocol1_21_9To1_21_11;
import com.viaversion.viaversion.protocols.v1_21to1_21_2.Protocol1_21To1_21_2;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static com.viaversion.nbt.stringified.SNBT.deserializeCompoundTag;

class HwPlainNameTest extends PlatformTestBase {

    @Test
    void reusesOnlyInertComponentsOnKnownProtocols() throws IOException {
        final var manager = Via.getManager().getProtocolManager();
        final CompoundTag name = deserializeCompoundTag("""
            {type:text,text:"Sword",color:gold,font:"minecraft:default",insertion:"copy",
             bold:1b,italic:0b,obfuscated:0b,strikethrough:0b,underlined:1b,extra:[{text:" +3"}]}""");
        final Tag expected = name.copy();
        for (final Protocol<?, ?, ?, ?> protocol : List.of(
            manager.getProtocol(Protocol1_20_5To1_21.class), manager.getProtocol(Protocol1_21To1_21_2.class),
            manager.getProtocol(Protocol1_21_2To1_21_4.class), manager.getProtocol(Protocol1_21_4To1_21_5.class),
            manager.getProtocol(Protocol1_21_5To1_21_6.class), manager.getProtocol(Protocol1_21_7To1_21_9.class),
            manager.getProtocol(Protocol1_21_9To1_21_11.class)
        )) {
            Assertions.assertSame(name, HwPlainName.backup(name, protocol));
            final UserConnectionImpl connection = connection(protocol);
            final Item item = item(protocol, name, new ListTag<>(List.of(name)));
            final Item rewritten = protocol.getItemRewriter().handleItemToClient(connection, item);
            Assertions.assertEquals(expected, rewritten.dataContainer().get(StructuredDataKey.ITEM_NAME));
            Assertions.assertEquals(new ListTag<>(List.of(expected)), rewritten.dataContainer().get(StructuredDataKey.CUSTOM_NAME));
            Assertions.assertNull(rewritten.dataContainer().get(StructuredDataKey.CUSTOM_DATA));
        }
        Assertions.assertNotSame(name, HwPlainName.backup(name, manager.getProtocol(Protocol1_21_6To1_21_7.class)));
    }

    @Test
    void backsUpNestedInteractiveAndUnknownFields() throws IOException {
        final var protocol = Via.getManager().getProtocolManager().getProtocol(Protocol1_21_4To1_21_5.class);
        for (final String field : List.of(
            "translate:another", "sprite:'item/apple'", "hoverEvent:{}", "hover_event:{}", "clickEvent:{}", "click_event:{}",
            "type:object", "nbt:path", "selector:'@s'", "keybind:jump", "unrecognized:1b", "bold:1", "extra:'bad'"
        )) {
            final CompoundTag name = deserializeCompoundTag("{text:root,extra:[{text:prefix},{text:child," + field + "}]}");
            final CompoundTag original = name.copy();
            final Tag backup = HwPlainName.backup(name, protocol);
            Assertions.assertNotSame(name, backup, field);
            name.getListTag("extra", CompoundTag.class).get(1).putString("text", "edited");
            Assertions.assertEquals(original, backup, field);
        }
    }

    @Test
    void preservesCustomTagCopySemanticsAndIterationOrder() {
        final var protocol = Via.getManager().getProtocolManager().getProtocol(Protocol1_21_4To1_21_5.class);
        final LinkedHashMap<String, Tag> fields = new LinkedHashMap<>(4, 0.75F, true);
        fields.put("extra", new ListTag<>(List.of(new StringTag("suffix"))));
        fields.put("text", new StringTag("name"));
        final CompoundTag tag = new CompoundTag(fields);
        Assertions.assertSame(tag, HwPlainName.backup(tag, protocol));
        Assertions.assertEquals(List.of("extra", "text"), List.copyOf(fields.keySet()));

        final ListTag<?> mixed = ListTag.of(List.of(new StringTag("text"), tag));
        Assertions.assertNotSame(mixed, HwPlainName.backup(mixed, protocol));
        final ListTag<StringTag> extended = new ListTag<>(StringTag.class) {
            @Override
            public ListTag<StringTag> copy() {
                return new ListTag<>(List.of(new StringTag("from copy")));
            }
        };
        extended.add(new StringTag("original"));
        final CompoundTag root = new CompoundTag();
        root.put("extra", extended);
        final CompoundTag backup = (CompoundTag) HwPlainName.backup(root, protocol);
        Assertions.assertEquals("from copy", backup.getListTag("extra", StringTag.class).get(0).getValue());
    }

    @Test
    void stopsAtDepthAndNodeLimits() {
        final var protocol = Via.getManager().getProtocolManager().getProtocol(Protocol1_21_4To1_21_5.class);
        final ListTag<StringTag> list = new ListTag<>(StringTag.class);
        for (int i = 0; i < 255; i++) {
            list.add(new StringTag("entry"));
        }
        // The list itself counts towards the 256 nodes.
        Assertions.assertSame(list, HwPlainName.backup(list, protocol));
        list.add(new StringTag("one more"));
        Assertions.assertNotSame(list, HwPlainName.backup(list, protocol));

        CompoundTag nested = new CompoundTag();
        nested.putString("text", "leaf");
        for (int i = 0; i < 8; i++) {
            final CompoundTag parent = new CompoundTag();
            parent.put("extra", new ListTag<>(List.of(nested)));
            nested = parent;
        }
        final ListTag<CompoundTag> atLimit = new ListTag<>(List.of(nested));
        Assertions.assertSame(atLimit, HwPlainName.backup(atLimit, protocol));
        final CompoundTag tooDeep = new CompoundTag();
        tooDeep.put("extra", atLimit);
        Assertions.assertNotSame(tooDeep, HwPlainName.backup(tooDeep, protocol));
    }

    @Test
    void restoresHoverAndClickEventsAfterItemSerialization() throws IOException {
        final var protocol = Via.getManager().getProtocolManager().getProtocol(Protocol1_21_4To1_21_5.class);
        roundTrip(protocol,
            "{text:hint,hoverEvent:{action:show_text,contents:{text:more}}}",
            "{text:page,extra:[{text:next,clickEvent:{action:change_page,value:'3'}}]}");
        roundTrip(protocol,
            "{text:hint,hoverEvent:{action:show_item,contents:{id:'minecraft:stone',count:3}}}",
            "{text:invalid,clickEvent:{action:change_page,value:'0'}}");
    }

    @Test
    void restoresTranslatedAndSpriteNamesAfterItemSerialization() throws IOException {
        final var manager = Via.getManager().getProtocolManager();
        roundTrip(manager.getProtocol(Protocol1_21To1_21_2.class),
            "{translate:'commands.publish.success',with:['25565']}",
            "{text:header,extra:[{translate:'commands.drop.no_loot_table'}]}");
        roundTrip(manager.getProtocol(Protocol1_21_9To1_21_11.class),
            "{sprite:'minecraft:item/apple'}",
            "{text:hint,hover_event:{action:show_text,value:{sprite:'block/stone'}}}");
    }

    private static void roundTrip(final Protocol<?, ?, ?, ?> protocol, final String name, final String custom) throws IOException {
        final UserConnectionImpl connection = connection(protocol);
        final CompoundTag itemName = deserializeCompoundTag(name);
        final CompoundTag customName = deserializeCompoundTag(custom);
        final Item item = item(protocol, itemName.copy(), customName.copy());
        final CompoundTag customData = new CompoundTag();
        customData.putString("owner", "keep");
        item.dataContainer().set(StructuredDataKey.CUSTOM_DATA, customData);

        final var rewriter = protocol.getItemRewriter();
        final Item client = rewriter.handleItemToClient(connection, item);
        for (final var key : List.of(StructuredDataKey.ITEM_NAME, StructuredDataKey.CUSTOM_NAME)) {
            final CompoundTag original = key == StructuredDataKey.ITEM_NAME ? itemName : customName;
            final String backup = rewriter.nbtTagName(key == StructuredDataKey.ITEM_NAME ? "item_name" : "custom_name");
            final CompoundTag expected = original.copy();
            protocol.getComponentRewriter().processTag(connection, expected);
            Assertions.assertNotEquals(original, expected, "The fixture must exercise a real rewrite");
            Assertions.assertEquals(expected, client.dataContainer().get(key));
            Assertions.assertEquals(original, client.dataContainer().get(StructuredDataKey.CUSTOM_DATA).get(backup));
        }

        final ByteBuf wire = Unpooled.buffer();
        try {
            protocol.mappedTypes().item().write(wire, client);
            final Item received = protocol.mappedTypes().item().read(wire);
            Assertions.assertFalse(wire.isReadable());
            final Item restored = rewriter.handleItemToServer(connection, received);
            Assertions.assertEquals(itemName, restored.dataContainer().get(StructuredDataKey.ITEM_NAME));
            Assertions.assertEquals(customName, restored.dataContainer().get(StructuredDataKey.CUSTOM_NAME));
            Assertions.assertEquals(deserializeCompoundTag("{owner:keep}"), restored.dataContainer().get(StructuredDataKey.CUSTOM_DATA));
        } finally {
            wire.release();
        }
    }

    private static UserConnectionImpl connection(final Protocol<?, ?, ?, ?> protocol) {
        final UserConnectionImpl connection = new UserConnectionImpl(null);
        connection.getProtocolInfo().setProtocolVersion(ProtocolVersion.v1_21_11);
        connection.getProtocolInfo().setServerProtocolVersion(ProtocolVersion.v1_16_4);
        protocol.init(connection);
        return connection;
    }

    private static Item item(final Protocol<?, ?, ?, ?> protocol, final Tag name, final Tag custom) {
        final StructuredItem item = new StructuredItem(1, 1);
        item.dataContainer().setIdLookup(protocol, false);
        item.dataContainer().set(StructuredDataKey.ITEM_NAME, name);
        item.dataContainer().set(StructuredDataKey.CUSTOM_NAME, custom);
        return item;
    }
}
