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
package com.viaversion.viaversion.common.hash;

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.data.FullMappings;
import com.viaversion.viaversion.api.minecraft.item.HashedItem;
import com.viaversion.viaversion.api.minecraft.item.HashedStructuredItem;
import com.viaversion.viaversion.common.PlatformTestBase;
import com.viaversion.viaversion.connection.UserConnectionImpl;
import com.viaversion.viaversion.protocols.v1_21_9to1_21_11.Protocol1_21_9To1_21_11;
import it.unimi.dsi.fastutil.ints.Int2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntLinkedOpenHashSet;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class HashedComponentIdTest extends PlatformTestBase {

    private Protocol1_21_9To1_21_11 protocol;
    private FullMappings mappings;
    private UserConnectionImpl connection;
    private HashedItem item;

    @BeforeEach
    void setUp() {
        protocol = Via.getManager().getProtocolManager().getProtocol(Protocol1_21_9To1_21_11.class);
        mappings = protocol.getMappingData().getDataComponentSerializerMappings();
        connection = new UserConnectionImpl(null);
        protocol.init(connection);
        // Make iteration order deterministic. Visit the component whose target is still occupied first.
        item = new HashedStructuredItem(1, 1, new Int2IntLinkedOpenHashMap(), new IntLinkedOpenHashSet());
    }

    @Test
    void addedComponentsKeepTheirOwnHashes() {
        // attribute_modifiers: 16 -> 13, enchantments: 13 -> 10
        item.dataHashesById().put(mappings.mappedId("attribute_modifiers"), 123);
        item.dataHashesById().put(mappings.mappedId("enchantments"), 456);

        final HashedItem result = protocol.getItemRewriter().handleHashedItem(connection, item);
        Assertions.assertEquals(2, result.dataHashesById().size());
        Assertions.assertEquals(123, result.dataHashesById().get(mappings.id("attribute_modifiers")));
        Assertions.assertEquals(456, result.dataHashesById().get(mappings.id("enchantments")));
    }

    @Test
    void removedComponentsKeepBothIds() {
        item.removedDataIds().add(mappings.mappedId("attribute_modifiers"));
        item.removedDataIds().add(mappings.mappedId("enchantments"));

        final HashedItem result = protocol.getItemRewriter().handleHashedItem(connection, item);
        Assertions.assertEquals(2, result.removedDataIds().size());
        Assertions.assertTrue(result.removedDataIds().contains(mappings.id("attribute_modifiers")));
        Assertions.assertTrue(result.removedDataIds().contains(mappings.id("enchantments")));
    }

    @Test
    void unmappedComponentDoesNotEraseRemappedOne() {
        // custom_name: 6 -> 5, use_effects: 5 -> absent
        item.dataHashesById().put(mappings.mappedId("custom_name"), 123);
        item.dataHashesById().put(mappings.mappedId("use_effects"), 456);

        final HashedItem result = protocol.getItemRewriter().handleHashedItem(connection, item);
        Assertions.assertEquals(1, result.dataHashesById().size());
        Assertions.assertEquals(123, result.dataHashesById().get(mappings.id("custom_name")));
    }
}
