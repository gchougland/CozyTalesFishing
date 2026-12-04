package com.hexvane.cozytalefishing.fish;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.hypixel.hytale.codec.ExtraInfo;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bson.BsonDocument;
import org.bson.BsonDouble;
import org.bson.BsonInt32;
import org.junit.jupiter.api.Test;

/** A server updating from 1.5.x keeps a config file that still has the settings of the removed fishing boat. */
class FishingModConfigUpgradeTest {
    @Test
    void configWithTheRemovedBoatSettingsStillLoads() throws Exception {
        BsonDocument file = BsonDocument.parse(Files.readString(Path.of(
            "src/main/resources/Server/CozyTalesFishing/Config/FishingModConfig/FishingModConfig.json")));
        file.put("ShadowsPerPlayerCap", new BsonInt32(7));
        file.put("BoatSpeedMultiplier", new BsonDouble(3.0));
        file.put("BoatPlacementMinWaterDepth", new BsonInt32(2));
        file.put("BoatBreakHitsRequired", new BsonInt32(3));

        FishingModConfig config = FishingModConfig.CODEC.decode(file, new ExtraInfo());

        assertEquals(7, config.getShadowsPerPlayerCap());
    }
}
