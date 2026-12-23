package com.koper.greenmarine.api.pack;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PackFeatureIdsTest {
    @Test void entityAndItemMappingsSwitchTaggingOn() {
        var terrain=PackTerrain.parse(JsonParser.parseString("{\"profile\":\"iris_separate_ao\",\"entities\":{\"minecraft:slime\":1804},\"items\":{\"minecraft:torch\":1024}}").getAsJsonObject());
        assertTrue(terrain.tagsFeatures());
        assertEquals(1804,terrain.entityId("minecraft:slime"));assertEquals(-1,terrain.entityId("minecraft:cow"));
        assertEquals(1024,terrain.itemId("minecraft:torch"));
    }
    @Test void olderConversionsKeepUntaggedVertices() {
        assertFalse(PackTerrain.parse(JsonParser.parseString("{\"profile\":\"iris_separate_ao\",\"blocks\":{}}").getAsJsonObject()).tagsFeatures());
        assertThrows(IllegalArgumentException.class,()->PackTerrain.parse(JsonParser.parseString("{\"profile\":\"iris_separate_ao\",\"items\":{}}").getAsJsonObject()));
    }
}
