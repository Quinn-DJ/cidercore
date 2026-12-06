package dev.cidercore;

import dev.cidercore.api.CidercoreApi;
import dev.cidercore.api.Translations;
import dev.cidercore.backend.CidercoreModules;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client entry point for the core mod.
 *
 * <p>Boots the mod, logs the API version and hands control to the core's module registry and
 * Metal backend bootstrap.</p>
 */
public final class CidercoreClient implements ClientModInitializer {
	public static final String MOD_ID = "cidercore";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitializeClient() {
		Translations.register(MOD_ID, CidercoreClient.class);
		LOGGER.info("Cidercore initialised (API version {})", CidercoreApi.API_VERSION);
		CidercoreModules.initialise();
		int sectionTest = Integer.getInteger("cidercore.sectionTest", 0);
		if (sectionTest > 0) {
			dev.cidercore.debug.SectionTestScene.register(sectionTest, Boolean.getBoolean("cidercore.sectionTest.shot"));
		}
	}
}
