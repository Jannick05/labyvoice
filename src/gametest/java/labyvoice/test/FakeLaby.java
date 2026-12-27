package labyvoice.test;

import com.sun.net.httpserver.HttpServer;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import net.laby.labyconnect.protocol.chat.ChatConversationType;
import net.laby.labyconnect.protocol.chat.ChatHistoryPage;
import net.laby.labyconnect.protocol.chat.ChatAttachmentEntry;
import net.laby.labyconnect.protocol.chat.ChatAttachmentType;
import net.laby.labyconnect.protocol.chat.ChatMessageEntry;
import net.laby.labyconnect.protocol.chat.ChatMessagePart;
import net.laby.labyconnect.protocol.chat.ChatMessageReactionEntry;
import net.laby.labyconnect.protocol.chat.ChatMessageState;
import net.laby.labyconnect.protocol.chat.conversation.DirectConversation;
import net.laby.labyconnect.protocol.chat.conversation.GroupConversation;
import net.laby.labyconnect.protocol.io.connection.AbstractConnection;
import net.laby.labyconnect.protocol.io.pipeline.codec.FrameCodec;
import net.laby.labyconnect.protocol.io.pipeline.codec.PacketBinaryCodec;
import net.laby.labyconnect.protocol.io.pipeline.handler.ReflectionPacketHandler;
import net.laby.labyconnect.protocol.packet.PacketRegistry;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatAttachmentUpload;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatAttachmentUrlRequest;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatHistoryRequest;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatMessageSend;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatReactionToggle;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatRead;
import net.laby.labyconnect.protocol.packet.client.connection.PacketClientOptions;
import net.laby.labyconnect.protocol.packet.client.connection.authentication.PacketClientAuthenticateMojang;
import net.laby.labyconnect.protocol.packet.client.connection.encryption.PacketClientEncryptionResponse;
import net.laby.labyconnect.protocol.packet.client.handshake.PacketClientHandshake;
import net.laby.labyconnect.protocol.packet.client.handshake.PacketClientKeepAliveRequest;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatTyping;
import net.laby.labyconnect.protocol.packet.client.session.PacketClientServerPresenceUpdate;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatTypingUpdate;
import net.laby.labyconnect.protocol.packet.client.subscription.PacketClientSubscribe;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatAttachmentUploaded;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatAttachmentUrl;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatHistoryResponse;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatMessageAccepted;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatMessageStateUpdate;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatMessageUpdate;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatReactionUpdate;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatRequestFailed;
import net.laby.labyconnect.protocol.packet.server.connection.authentication.PacketServerAuthenticateResult;
import net.laby.labyconnect.protocol.packet.server.connection.encryption.PacketServerEncryptionRequest;
import net.laby.labyconnect.protocol.packet.server.conversation.PacketServerConversationListSnapshot;
import net.laby.labyconnect.protocol.packet.server.friends.PacketServerFriendListSnapshot;
import net.laby.labyconnect.protocol.packet.server.friends.model.FriendEntry;
import net.laby.labyconnect.protocol.packet.server.handshake.PacketServerHandshakeComplete;
import net.laby.labyconnect.protocol.packet.server.handshake.PacketServerKeepAliveResponse;
import net.laby.labyconnect.protocol.user.DeviceType;
import net.laby.labyconnect.protocol.user.UserStatus;
import net.laby.labyconnect.protocol.user.presence.ServerPresence;
import net.laby.labyconnect.protocol.util.EncryptionUtil;
import org.apache.logging.log4j.Level;

import javax.crypto.SecretKey;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.security.KeyPair;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Stands in for LabyMod's friend server on this computer: same packets and encryption, made-up friends. */
final class FakeLaby {
    static final UUID BO = new UUID(0, 1), EVA = new UUID(0, 2), KIM = new UUID(0, 3);
    static final long BO_CHAT = 7, GROUP_CHAT = 9;

    final List<String> log = new CopyOnWriteArrayList<>();
    final int port;
    /** The files its web server has, by name. */
    final Map<String, byte[]> files = new ConcurrentHashMap<>();
    private final HttpServer web = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    private ByteArrayOutputStream upload;
    volatile PacketServerAuthenticateResult.Type answer = PacketServerAuthenticateResult.Type.OK;
    volatile String joined;
    private final KeyPair keys = EncryptionUtil.generateKeyPair();
    private volatile Peer peer;
    private volatile UUID player;
    private volatile long nextId = 1000;

    FakeLaby() throws Exception {
        PacketRegistry.initialize();
        web.createContext("/", exchange -> {
            byte[] file = files.get(exchange.getRequestURI().getPath().substring(1));
            log.add("GET " + exchange.getRequestURI());
            exchange.sendResponseHeaders(file == null ? 403 : 200, file == null ? -1 : file.length);
            if (file != null) exchange.getResponseBody().write(file);
            exchange.close();
        });
        web.setExecutor(task -> Thread.ofPlatform().daemon().start(task));
        web.start();
        port = ((InetSocketAddress) new ServerBootstrap().group(new NioEventLoopGroup(1, Thread.ofPlatform().daemon().factory())).channel(NioServerSocketChannel.class)
                .childHandler(new ChannelInitializer<Channel>() {
                    @Override
                    protected void initChannel(Channel channel) {
                        ReflectionPacketHandler handler = new ReflectionPacketHandler();
                        peer = new Peer(channel);
                        handle(handler, peer);
                        channel.pipeline().addLast(new FrameCodec()).addLast("binary_codec", new PacketBinaryCodec(peer)).addLast(handler);
                    }
                }).bind("localhost", 0).sync().channel().localAddress()).getPort();
    }

    private void handle(ReflectionPacketHandler handler, Peer peer) {
        String serverId = "test";
        handler.on(PacketClientHandshake.class, packet -> {
            log.add("handshake " + packet.getClientVersion());
            peer.sendPacket(new PacketServerEncryptionRequest(serverId, keys.getPublic().getEncoded(), EncryptionUtil.generateVerifyToken()));
        });
        SecretKey[] secret = new SecretKey[1];
        handler.on(PacketClientEncryptionResponse.class, packet -> {
            try {
                secret[0] = EncryptionUtil.decodeSecretKey(EncryptionUtil.decrypt(keys.getPrivate(), packet.getSharedSecret()));
                peer.encrypt(secret[0]);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            peer.sendPacket(new PacketServerHandshakeComplete());
        });
        handler.on(PacketClientKeepAliveRequest.class, packet -> peer.sendPacket(new PacketServerKeepAliveResponse(packet.timestamp())));
        handler.on(PacketClientOptions.class, packet -> log.add("options " + packet.getShowServer() + " " + packet.getStatus()));
        handler.on(PacketClientServerPresenceUpdate.class, packet -> log.add("server " + packet.toPresence(0).getHostname() + ":" + packet.toPresence(0).getPort()));
        handler.on(PacketClientAuthenticateMojang.class, packet -> {
            String hash = EncryptionUtil.getServerIdHash(serverId, secret[0], keys.getPublic());
            log.add("login " + (hash.equals(packet.getSecret()) && hash.equals(joined)));
            player = packet.getUniqueId();
            peer.sendPacket(new PacketServerAuthenticateResult(answer, player));
        });
        handler.on(PacketClientSubscribe.class, packet -> {
            log.add("subscribe " + packet.getTopic());
            if (packet.getTopic().equals("friends")) {
                List<FriendEntry> friends = new ArrayList<>(List.of(
                        new FriendEntry(KIM, "Kim", UserStatus.OFFLINE, DeviceType.UNKNOWN, 0, System.currentTimeMillis() - 3 * 3_600_000, 0),
                        new FriendEntry(EVA, "Eva", UserStatus.AWAY, DeviceType.APP, 0, 0, 0),
                        new FriendEntry(BO, "Bo", UserStatus.ONLINE, DeviceType.CLIENT, 0, 0, BO_CHAT, new ServerPresence("example.net", 25565, "", false, 0))));
                friends.add(new FriendEntry(new UUID(2, 1), "Lea", UserStatus.BUSY, DeviceType.LAUNCHER, 0, 0, 0));
                friends.add(new FriendEntry(new UUID(2, 2), "Max", UserStatus.ONLINE, DeviceType.WEB, 0, 0, 0));
                for (int i = 0; i < 30; i++) friends.add(new FriendEntry(new UUID(1, i), "Offline" + i, UserStatus.OFFLINE, DeviceType.UNKNOWN, 0, 0, 0));
                peer.sendPacket(new PacketServerFriendListSnapshot(friends.toArray(FriendEntry[]::new)));
            } else if (packet.getTopic().equals("conversations")) {
                peer.sendPacket(new PacketServerConversationListSnapshot(new DirectConversation[]{new DirectConversation(BO_CHAT, 100, 0, 100, 0, 1, BO, "Bo",
                        UserStatus.ONLINE, DeviceType.CLIENT, 0, 0, null, null, null, null)}, new GroupConversation[0]));
            }
        });
        handler.on(PacketClientChatHistoryRequest.class, packet -> {
            log.add("history " + packet.getConversationId() + " before " + packet.getBeforeMessageId());
            // 100 messages, one a minute; the newest first, to see that the mod sorts them
            long before = packet.getBeforeMessageId() == 0 ? 101 : packet.getBeforeMessageId();
            List<ChatMessageEntry> page = new ArrayList<>();
            for (long id = before - 1; id > 0 && page.size() < packet.getLimit(); id--) {
                page.add(message(id, BO_CHAT, id % 3 == 0 ? player : BO, id % 20 == 0 ? "A long message " + id + " that has to be broken over more than one line, because it is far too wide for the window it is shown in, even when that is large." : "Message " + id,
                        System.currentTimeMillis() - (101 - id) * 60_000 * (id % 10 == 0 ? 6 : 1)));
            }
            peer.sendPacket(new PacketServerChatHistoryResponse(new ChatHistoryPage(packet.getConversationId(), ChatConversationType.DIRECT, page.toArray(ChatMessageEntry[]::new), before > packet.getLimit() + 1)));
        });
        handler.on(PacketClientChatTyping.class, packet -> log.add("typing " + packet.getConversationId() + " " + packet.isTyping()));
        handler.on(PacketClientChatRead.class, packet -> log.add("read " + packet.getMessageId()));
        handler.on(PacketClientChatAttachmentUpload.class, packet -> {
            if (packet.getOffset() == 0) upload = new ByteArrayOutputStream();
            upload.writeBytes(packet.getData());
            boolean done = upload.size() == packet.getTotalSize();
            if (done) {
                log.add("upload " + packet.getFileName() + " " + packet.getWidth() + "x" + packet.getHeight());
                files.put(packet.getFileName(), upload.toByteArray());
            }
            boolean right = packet.getOffset() + packet.getData().length == upload.size() && packet.getData().length <= 65536;
            peer.sendPacket(new PacketServerChatAttachmentUploaded(packet.getRequestId(), upload.size(), done ? packet.getFileName() : null, right ? null : "WRONG_OFFSET"));
        });
        handler.on(PacketClientChatAttachmentUrlRequest.class, packet -> {
            log.add("url " + packet.getAttachmentId());
            peer.sendPacket(new PacketServerChatAttachmentUrl(picture(packet.getAttachmentId(), 0)));
        });
        handler.on(PacketClientChatReactionToggle.class, packet -> {
            log.add("react " + packet.getMessageId() + " " + packet.getEmoji() + " " + packet.isAdd());
            peer.sendPacket(new PacketServerChatReactionUpdate(packet.getConversationId(), packet.getMessageId(), reactions(packet.isAdd() ? packet.getEmoji() : null)));
        });
        handler.on(PacketClientChatMessageSend.class, packet -> {
            if (packet.getPendingAttachmentIds().length > 0) {
                log.add("sent picture " + packet.getPendingAttachmentIds()[0] + " " + packet.getParts().length);
                peer.sendPacket(new PacketServerChatMessageAccepted(packet.getRequestId()));
                write(player, picture(packet.getPendingAttachmentIds()[0], 0));
                return;
            }
            String text = packet.getParts()[0].getText();
            log.add("sent " + packet.getConversationId() + " " + packet.getTargetUser() + " " + text);
            if (text.equals("refuse")) {
                peer.sendPacket(new PacketServerChatRequestFailed(PacketServerChatRequestFailed.Reason.RATE_LIMITED)
                        .withContext(packet.getRequestId(), packet.getConversationId(), PacketServerChatRequestFailed.Operation.SEND));
                return;
            }
            if (!text.equals("slow")) peer.sendPacket(new PacketServerChatMessageAccepted(packet.getRequestId()));
            if (packet.getConversationId() == BO_CHAT && !text.equals("slow")) write(BO_CHAT, player, text, 1);
        });
    }

    private static ChatMessageEntry message(long id, long conversation, UUID sender, String text, long time) {
        return new ChatMessageEntry(id, conversation, sender, new ChatMessagePart[]{ChatMessagePart.text(text)}, new ChatAttachmentEntry[0], ChatMessageState.SENT, time, 0, false);
    }

    /** Bo's reactions, and yours if there is one. */
    private ChatMessageReactionEntry[] reactions(String yours) {
        ChatMessageReactionEntry heart = new ChatMessageReactionEntry("❤️", new UUID[]{BO}), party = new ChatMessageReactionEntry("🎉", new UUID[]{BO});
        return yours == null ? new ChatMessageReactionEntry[]{heart, party} : new ChatMessageReactionEntry[]{new ChatMessageReactionEntry(yours, new UUID[]{BO, player}), heart, party};
    }

    /** One of the files. With an expired time, its address does not work. */
    ChatAttachmentEntry picture(String name, long expires) {
        return new ChatAttachmentEntry(name, ChatAttachmentType.IMAGE, "key", "http://localhost:" + web.getAddress().getPort() + "/" + (expires > 0 ? "old-" : "") + name, expires,
                name, name.endsWith("gif") ? "image/gif" : "image/png", 0, name.startsWith("wide") ? 400 : 160, name.startsWith("wide") ? 100 : 120, 0);
    }

    /** A new message with only files. */
    void write(UUID sender, ChatAttachmentEntry... files) {
        peer.sendPacket(new PacketServerChatMessageUpdate(new ChatMessageEntry(nextId++, BO_CHAT, sender, new ChatMessagePart[0], files, ChatMessageState.SENT,
                System.currentTimeMillis(), 0, false), PacketServerChatMessageUpdate.UpdateType.CREATED));
    }

    /** A new message; the real server can send the same one twice. */
    void write(long conversation, UUID sender, String text, int times) {
        ChatMessageEntry message = message(nextId++, conversation, sender, text, System.currentTimeMillis());
        for (int i = 0; i < times; i++) peer.sendPacket(new PacketServerChatMessageUpdate(message, PacketServerChatMessageUpdate.UpdateType.CREATED));
    }

    /** Bo reads your messages up to this one. */
    void read(long message) {
        peer.sendPacket(new PacketServerChatMessageStateUpdate(BO_CHAT, message, ChatMessageState.READ));
    }

    void typing(boolean typing) {
        peer.sendPacket(new PacketServerChatTypingUpdate(BO_CHAT, null, BO, typing));
    }

    void drop() {
        peer.close();
    }

    private static final class Peer extends AbstractConnection {
        Peer(Channel channel) {
            super(channel);
        }

        void encrypt(SecretKey secret) throws Exception {
            initializeEncryption(secret);
        }

        @Override
        public void log(Level level, String message) {
            System.out.println("FakeLaby: " + message);
        }
    }
}
