package minecraftmcp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Accepts calls from the MCP server: one JSON line in, one JSON line out, then the connection closes. */
final class GameSocket {
	private static final Logger LOG = LoggerFactory.getLogger("minecraft-mcp");
	private static final Gson GSON = new GsonBuilder().serializeNulls().create();

	static void start(Tools tools) {
		String runtimeDir = System.getenv("XDG_RUNTIME_DIR");
		if (runtimeDir == null) {
			LOG.error("XDG_RUNTIME_DIR is not set, so the model cannot connect");
			return;
		}
		try {
			ServerSocketChannel server = listen(Path.of(runtimeDir));
			// The process can outlive the game by a while, and must not block the next one.
			ClientLifecycleEvents.CLIENT_STOPPING.register(client -> close(server));
			Thread.ofVirtual().start(() -> acceptAll(server, tools));
		} catch (IOException e) {
			LOG.error("The model cannot connect: {}", e.getMessage());
		}
	}

	/** The directory keeps other users out, so there is no token. */
	private static ServerSocketChannel listen(Path directory) throws IOException {
		Set<PosixFilePermission> others = EnumSet.copyOf(Files.getPosixFilePermissions(directory));
		others.removeAll(EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE));
		if (!others.isEmpty()) {
			throw new IOException(directory + " is open to other users");
		}
		Path path = directory.resolve("minecraft-mcp.sock");
		UnixDomainSocketAddress address = UnixDomainSocketAddress.of(path);
		if (Files.exists(path)) {
			try (SocketChannel other = SocketChannel.open(address)) {
				throw new IllegalStateException();
			} catch (IllegalStateException e) {
				throw new IOException("another game is already using " + path);
			} catch (IOException e) {
				Files.delete(path); // left behind by a game that crashed
			}
		}
		ServerSocketChannel server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
		server.bind(address);
		return server;
	}

	private static void close(ServerSocketChannel server) {
		try {
			Path path = ((UnixDomainSocketAddress) server.getLocalAddress()).getPath();
			server.close();
			Files.deleteIfExists(path);
		} catch (IOException e) {
			LOG.warn("Could not close the connection for the model", e);
		}
	}

	private static void acceptAll(ServerSocketChannel server, Tools tools) {
		while (true) {
			try {
				SocketChannel connection = server.accept();
				Thread.ofVirtual().start(() -> serve(connection, tools));
			} catch (ClosedChannelException e) {
				return;
			} catch (IOException e) {
				LOG.error("The model can no longer connect", e);
				return;
			}
		}
	}

	private static void serve(SocketChannel connection, Tools tools) {
		// Only the connection is closed: closing the reader would wait for stopOnHangUp to finish reading.
		BufferedReader in = new BufferedReader(Channels.newReader(connection, StandardCharsets.UTF_8));
		try (connection) {
			CompletableFuture<JsonObject> answer = answer(in.readLine(), tools);
			Thread.ofVirtual().start(() -> stopOnHangUp(in, answer, tools));
			JsonObject reply = answer.join();
			connection.write(ByteBuffer.wrap((GSON.toJson(reply) + "\n").getBytes(StandardCharsets.UTF_8)));
		} catch (IOException e) {
			LOG.debug("The model hung up", e);
		}
	}

	/** Nothing more is ever sent, so the read only returns when the caller hangs up. */
	private static void stopOnHangUp(BufferedReader in, CompletableFuture<JsonObject> answer, Tools tools) {
		try {
			in.read();
		} catch (IOException e) {
			// hung up as well
		}
		if (!answer.isDone()) {
			tools.call("stop", new JsonObject());
		}
	}

	private static CompletableFuture<JsonObject> answer(String line, Tools tools) {
		try {
			JsonObject request = JsonParser.parseString(line).getAsJsonObject();
			return tools.call(request.get("tool").getAsString(), request.getAsJsonObject("args"))
					.exceptionally(e -> Tools.error("Invalid arguments."));
		} catch (RuntimeException e) {
			return CompletableFuture.completedFuture(Tools.error("Malformed request."));
		}
	}
}
