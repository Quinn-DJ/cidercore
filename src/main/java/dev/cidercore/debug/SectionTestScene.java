package dev.cidercore.debug;

import com.mojang.blaze3d.platform.InputConstants;
import dev.cidercore.CidercoreClient;
import dev.cidercore.api.CidercoreApi;
import dev.cidercore.api.FrameStage;
import dev.cidercore.api.section.SectionArena;
import dev.cidercore.api.section.SectionBuffer;
import dev.cidercore.api.section.SectionDrawList;
import dev.cidercore.api.section.SectionRenderer;
import dev.cidercore.api.section.SectionStats;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Dev-only Phase 1 harness for the section draw path ({@code -Dcidercore.sectionTest=N}).
 *
 * <p>Builds N synthetic 8×8 quads arranged as a rolling field, one section each, split into three material groups,
 * and draws them with the section renderer in {@code AFTER_OPAQUE}. The quads use the vanilla terrain vertex format
 * (28-byte {@code BLOCK} vertices, 16-byte {@code CHUNK_DATA_INSTANCED} records), so the vanilla terrain pipeline
 * that is current at that point draws them without a custom pipeline. Stats are logged every 60 frames.</p>
 *
 * <p>Options: {@code -Dcidercore.sectionTest.shot=true} teleports the player above the field, hides the HUD, takes a
 * screenshot at frame 240 and exits. Never enabled without the system property.</p>
 */
public final class SectionTestScene {
	private static final Logger LOGGER = LoggerFactory.getLogger(CidercoreClient.MOD_ID);
	private static final int VERTEX_STRIDE = 28;
	private static final int VERTEX_BYTES = 4 * VERTEX_STRIDE;
	private static final int INDEX_BYTES = 6 * 4;

	private static final int SPACING = 32;
	private final int targetSections;
	private final boolean screenshot;
	private final int side;
	private @Nullable SectionRenderer renderer;
	private SectionBuffer[] buffers = new SectionBuffer[0];
	private int[] positions = new int[0];
	private boolean built;
	private boolean teleported;
	private boolean shot;
	private final boolean culling = !"false".equals(System.getProperty("cidercore.sectionTest.cull", "true"));
	private boolean summaryLogged;
	private int frame;
	private final long[] buildNanos = new long[256];
	private int samples;
	private long lastDrawnBytes;

	private SectionTestScene(final int targetSections, final boolean screenshot) {
		this.targetSections = targetSections;
		this.screenshot = screenshot;
		this.side = Math.max(1, (int) Math.ceil(Math.sqrt(targetSections)));
	}

	/** Registers the harness; called from client init only when the system property is set. */
	public static void register(final int sections, final boolean screenshot) {
		SectionTestScene scene = new SectionTestScene(sections, screenshot);
		CidercoreApi.frameStages().register(FrameStage.Hook.BEFORE_FRAME, 100, context -> scene.beforeFrame());
		CidercoreApi.frameStages().register(FrameStage.Hook.AFTER_OPAQUE, 100, context -> scene.afterOpaque(context.renderPass(), context.levelRenderState()));
		LOGGER.info("Cidercore: section test scene queued ({} sections, {}×{} grid, shot={})", sections, scene.side, scene.side, screenshot);
	}

	private void beforeFrame() {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null) {
			return;
		}
		if (!this.teleported) {
			this.teleported = true;
			client.options.renderDistance().set(32);
			client.options.fov().set(70);
			client.options.tutorialStep = TutorialSteps.NONE;
			client.options.pauseOnLostFocus = false;
			var server = client.getSingleplayerServer();
			if (server != null) {
				server.execute(() -> {
					if (server.getPlayerList().getPlayers().isEmpty()) {
						return;
					}
					ServerPlayer player = server.getPlayerList().getPlayers().get(0);
					player.setGameMode(GameType.SPECTATOR);
					double z = -(this.side * (double) SPACING) / 2.0 - 250.0;
					player.teleportTo(server.overworld(), 0.5D, 360.0D, z, Set.of(), 0.0F, 20.0F, false);
					LOGGER.info("Cidercore: section test camera at 0.5,360,{}", z);
				});
			}
		}
		if (!this.built) {
			this.build();
		}
	}

	private void build() {
		SectionRenderer sectionRenderer = CidercoreApi.sections();
		if (sectionRenderer == null) {
			return;
		}
		SectionArena arena = sectionRenderer.arena();
		this.renderer = sectionRenderer;
		this.buffers = new SectionBuffer[this.targetSections];
		this.positions = new int[this.targetSections * 3];
		ByteBuffer vertices = ByteBuffer.allocateDirect(VERTEX_BYTES).order(ByteOrder.nativeOrder());
		ByteBuffer indices = ByteBuffer.allocateDirect(INDEX_BYTES).order(ByteOrder.nativeOrder());
		int built = 0;
		for (int i = 0; i < this.targetSections; i++) {
			int x = (i % this.side) * SPACING - this.side * (SPACING / 2);
			int z = (i / this.side) * SPACING - this.side * (SPACING / 2);
			int y = 240; // flat field: sections must tile without gaps, so a missing or misplaced one is obvious
			SectionBuffer buffer = arena.allocate(VERTEX_STRIDE, VERTEX_BYTES, INDEX_BYTES);
			if (buffer == null) {
				LOGGER.warn("Cidercore: section test arena full after {} sections", built);
				break;
			}
			this.fill(vertices, i);
			this.fillIndices(indices);
			vertices.flip();
			indices.flip();
			arena.upload(buffer, vertices, indices);
			vertices.clear();
			indices.clear();
			this.buffers[built] = buffer;
			this.positions[built * 3] = x;
			this.positions[built * 3 + 1] = y;
			this.positions[built * 3 + 2] = z;
			built++;
		}
		this.buffers = Arrays.copyOf(this.buffers, built);
		this.built = true;
		LOGGER.info("Cidercore: section test built {} sections ({} KB vertices, {} KB indices)", built, built * VERTEX_BYTES / 1024, built * INDEX_BYTES / 1024);
	}

	/** One 8×8 quad in the vanilla terrain vertex format (Position, Color RGBA8, UV0, UV2 as two shorts). */
	private void fill(final ByteBuffer buffer, final int index) {
		int shade = (index % 2 == 0) ? 210 : 120;
		int r = shade;
		int g = (index / 3) % 2 == 0 ? 140 : 90;
		int b = 60;
		for (int corner = 0; corner < 4; corner++) {
			int px = (corner == 1 || corner == 2) ? SPACING : 0;
			int pz = (corner >= 2) ? SPACING : 0;
			buffer.putFloat((float) px);
			buffer.putFloat(0.0F);
			buffer.putFloat((float) pz);
			buffer.put((byte) r).put((byte) g).put((byte) b).put((byte) 255);
			buffer.putFloat(0.02F).putFloat(0.02F);
			buffer.putShort((short) 240).putShort((short) 240);
		}
	}

	private void fillIndices(final ByteBuffer indices) {
		// Counter-clockwise seen from above (+Y): the terrain pipeline culls back faces.
		indices.putInt(0).putInt(2).putInt(1);
		indices.putInt(0).putInt(3).putInt(2);
	}

	private void afterOpaque(final com.mojang.renderpearl.api.commands.RenderPass pass, final net.minecraft.client.renderer.state.level.LevelRenderState levelRenderState) {
		SectionRenderer sectionRenderer = this.renderer;
		if (sectionRenderer == null || !this.built) {
			return;
		}
		SectionDrawList list = sectionRenderer.list();
		list.clear();
		if (this.culling) {
			list.camera(levelRenderState);
		}
		for (int i = 0; i < this.buffers.length; i++) {
			int x = this.positions[i * 3];
			int y = this.positions[i * 3 + 1];
			int z = this.positions[i * 3 + 2];
			if (this.culling) {
				list.addCulled(this.buffers[i], i % 3, x, y, z, SPACING, 1.0F, Float.MAX_VALUE);
			} else {
				list.add(this.buffers[i], i % 3, x, y, z, 1.0F);
			}
		}
		sectionRenderer.draw(pass);
		this.frame++;
		SectionStats stats = list.stats();
		this.lastDrawnBytes = stats.drawnBytes();
		if (this.frame > 30 && this.samples < this.buildNanos.length) {
			this.buildNanos[this.samples++] = stats.buildNanos();
		}
		if (this.frame % 60 == 0) {
			LOGGER.info("Cidercore: section test frame {} — submitted {}, culled {}, {} groups, build {} µs, drawn {} MB",
				this.frame, stats.sections(), stats.culled(), stats.groups(), micros(stats.buildMicros()), megabytes(stats.drawnBytes()));
		}
		if (this.frame == 180 && !this.summaryLogged) {
			this.summaryLogged = true;
			this.logSummary();
		}
		if (this.frame == 225) {
			Minecraft client = Minecraft.getInstance();
			client.setScreenAndShow(null);
			KeyMapping.click(InputConstants.getKey("key.keyboard.f1"));
		}
		if (this.frame == 240 && this.screenshot && !this.shot) {
			// In-pass screenshots are illegal (the encoder already has an open pass), so the harness marks the gate
			// and leaves a few seconds for an external window capture, then exits.
			this.shot = true;
			LOGGER.info("Cidercore: section test gate reached at frame {} (capture the window now)", this.frame);
			new Thread(() -> {
				try {
					Thread.sleep(6000L);
				} catch (InterruptedException ignored) {
				}
				System.exit(0);
			}, "cidercore-section-test-exit").start();
		}
	}

	private static String micros(final double value) {
		return String.format(java.util.Locale.ROOT, "%.3f", value);
	}

	private static String megabytes(final long bytes) {
		return String.format(java.util.Locale.ROOT, "%.2f", bytes / 1048576.0);
	}

	private void logSummary() {
		if (this.samples == 0) {
			return;
		}
		long[] sorted = Arrays.copyOf(this.buildNanos, this.samples);
		Arrays.sort(sorted);
		long p50 = sorted[this.samples / 2];
		long p95 = sorted[Math.min(this.samples - 1, (int) (this.samples * 0.95))];
		long max = sorted[this.samples - 1];
		SectionStats stats = this.renderer.list().stats();
		LOGGER.info("Cidercore: section test summary — {} sections total, submitted {}, culled {}, build p50 {} µs, p95 {} µs, max {} µs, drawn {} MB",
			this.buffers.length, stats.sections(), stats.culled(), micros(p50 / 1.0e3), micros(p95 / 1.0e3), micros(max / 1.0e3), megabytes(this.lastDrawnBytes));
	}
}
