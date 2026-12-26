package labyvoice;

import net.laby.labyconnect.client.LabyConnectClient;
import net.laby.labyconnect.client.channel.Connection;
import net.laby.labyconnect.protocol.chat.ChatAttachmentEntry;
import net.laby.labyconnect.protocol.chat.ChatAttachmentType;
import net.laby.labyconnect.protocol.chat.ChatMessageEntry;
import net.laby.labyconnect.protocol.chat.ChatMessagePart;
import net.laby.labyconnect.protocol.chat.ChatMessageReactionEntry;
import net.laby.labyconnect.protocol.chat.ChatMessageState;
import net.laby.labyconnect.protocol.chat.conversation.DirectConversation;
import net.laby.labyconnect.protocol.packet.Packet;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatAttachmentUpload;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatAttachmentUrlRequest;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatHistoryRequest;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatMessageSend;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatReactionToggle;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatRead;
import net.laby.labyconnect.protocol.packet.client.connection.PacketClientOptions;
import net.laby.labyconnect.protocol.packet.client.connection.authentication.PacketClientAuthenticateMojang;
import net.laby.labyconnect.protocol.packet.client.handshake.PacketClientHandshake;
import net.laby.labyconnect.protocol.packet.client.chat.PacketClientChatTyping;
import net.laby.labyconnect.protocol.packet.client.session.PacketClientServerPresenceUpdate;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatAttachmentUploaded;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatTypingUpdate;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatAttachmentUrl;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatHistoryResponse;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatMessageAccepted;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatMessageStateUpdate;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatMessageUpdate;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatReactionUpdate;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatReadUpdate;
import net.laby.labyconnect.protocol.packet.server.chat.PacketServerChatRequestFailed;
import net.laby.labyconnect.protocol.packet.server.connection.authentication.PacketServerAuthenticateResult;
import net.laby.labyconnect.protocol.packet.server.conversation.PacketServerConversationListSnapshot;
import net.laby.labyconnect.protocol.packet.server.conversation.PacketServerConversationUpdate;
import net.laby.labyconnect.protocol.packet.server.friends.PacketServerFriendListSnapshot;
import net.laby.labyconnect.protocol.packet.server.friends.PacketServerFriendUpdate;
import net.laby.labyconnect.protocol.packet.server.friends.model.FriendEntry;
import net.laby.labyconnect.protocol.packet.server.handshake.PacketServerHandshakeComplete;
import net.laby.labyconnect.protocol.packet.server.handshake.PacketServerKeepAliveResponse;
import net.laby.labyconnect.protocol.subscription.Topic;
import net.laby.labyconnect.protocol.user.DeviceType;
import net.laby.labyconnect.protocol.user.UserStatus;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.sounds.SoundEvents;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The connection to LabyMod's friend server. Friends and messages are only touched on the game thread. */
public final class Friends {
    private static final int PAGE = 50; // messages per request, like LabyMod
    static final String SENDING = "sender...";
    private static final String PICTURE = "[billede]";
    private static final int CHUNK = 65_536; // bytes per packet, like LabyMod
    private static final long MIN_DELAY = 30_000, MAX_DELAY = 600_000, TIMEOUT = 25_000;

    /** A message you wrote that the server has not sent back yet. The status is empty once the server has accepted it. */
    public record Pending(int request, String text, String status) {
    }

    public static final class Friend {
        public final UUID id;
        public FriendEntry entry; // null when not on the friend list
        public int unread;
        public final TreeMap<Long, ChatMessageEntry> messages = new TreeMap<>();
        public final List<Pending> pending = new ArrayList<>();
        long conversation; // 0 until the first message
        private long last, read; // message ids
        long seen; // the newest of your messages that the friend has read
        private long talked; // when either of you last wrote
        private boolean requested, loading, more;
        private long typing; // until this time, or 0

        private Friend(UUID id) {
            this.id = id;
        }

        public boolean typing() {
            return typing > 0;
        }

        public boolean online() {
            return entry.getStatus() != null && entry.getStatus() != UserStatus.OFFLINE;
        }
    }

    private final LabyConnectClient client = new LabyConnectClient();
    private final Map<UUID, Friend> people = new HashMap<>();
    private final String host, clientVersion;
    private final int port;
    Friend open; // the chat to show when the screen opens again, or null
    private Friend viewing, typingTo;
    private long typingSent, typed;
    private int requests;
    private String shared = "";
    private long sharedAt;
    private final ExecutorService uploader = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory()); // one at a time, like LabyMod
    private final Map<Integer, CompletableFuture<PacketServerChatAttachmentUploaded>> uploads = new ConcurrentHashMap<>();
    private final Map<String, Long> renewed = new HashMap<>();
    /** Changes whenever something on the screen may have. */
    int version;
    private volatile String status = "Forbinder til LabyMod...";
    private volatile boolean authenticated, locked;
    private volatile long alive, since, next, delay = MIN_DELAY;

    Friends(String host, int port, String clientVersion, Voice.Login login) {
        this.host = host;
        this.port = port;
        this.clientVersion = clientVersion;
        client.registerConnectListener(connection -> {
            alive = System.currentTimeMillis();
            connection.sendPacket(new PacketClientHandshake(connection.getProtocolVersion(), DeviceType.CLIENT, clientVersion));
        });
        client.registerDisconnectListener(() -> {
            long now = System.currentTimeMillis();
            if (authenticated && now - since > 60_000) delay = MIN_DELAY;
            if (authenticated) status = "Mistede forbindelsen, prøver igen snart";
            authenticated = false;
            uploads.values().forEach(upload -> upload.completeExceptionally(new IOException("disconnected")));
            next = now + delay + ThreadLocalRandom.current().nextLong(10_000);
            Minecraft.getInstance().execute(this::disconnected);
        });
        client.on(PacketServerKeepAliveResponse.class, packet -> alive = System.currentTimeMillis());
        client.on(PacketServerHandshakeComplete.class, packet -> {
            Connection connection = client.getConnection();
            client.sendPacket(options());
            Thread.startVirtualThread(() -> login(login, connection)); // the Minecraft login is a blocking web request
        });
        on(PacketServerAuthenticateResult.class, this::result);
        on(PacketServerFriendListSnapshot.class, packet -> {
            people.values().forEach(friend -> friend.entry = null);
            for (FriendEntry entry : packet.getFriends()) entry(entry);
        });
        on(PacketServerFriendUpdate.class, packet -> {
            entry(packet.getFriend());
            if (packet.getType() == PacketServerFriendUpdate.UpdateType.REMOVED) friend(packet.getFriend().getUuid()).entry = null;
        });
        on(PacketServerConversationListSnapshot.class, packet -> {
            for (DirectConversation conversation : packet.getDirectConversations()) conversation(conversation);
        });
        on(PacketServerConversationUpdate.class, packet -> {
            if (packet.getDirectConversation() != null) conversation(packet.getDirectConversation());
        });
        client.on(PacketServerChatAttachmentUploaded.class, packet -> {
            CompletableFuture<PacketServerChatAttachmentUploaded> upload = uploads.get(packet.getRequestId());
            if (upload != null) upload.complete(packet);
        });
        on(PacketServerChatAttachmentUrl.class, packet -> {
            ChatAttachmentEntry fresh = packet.getAttachment();
            for (Friend friend : people.values()) for (ChatMessageEntry message : friend.messages.values()) {
                if (message.getAttachments() != null) Arrays.asList(message.getAttachments()).replaceAll(old -> old.getId().equals(fresh.getId()) ? fresh : old);
            }
        });
        on(PacketServerChatReactionUpdate.class, packet -> {
            Friend friend = conversation(packet.getConversationId());
            if (friend == null) return;
            friend.messages.computeIfPresent(packet.getMessageId(), (id, old) -> new ChatMessageEntry(id, old.getConversationId(), old.getSender(), old.getParts(), old.getAttachments(),
                    old.getState(), old.getCreatedAt(), old.getEditedAt(), old.isDeleted(), old.getReplyTo(), packet.getReactions()));
        });
        on(PacketServerChatTypingUpdate.class, packet -> {
            Friend friend = packet.getConversationId() > 0 ? conversation(packet.getConversationId()) : people.get(packet.getConversationUser());
            if (friend == null || packet.getTypingUser() != null && !friend.id.equals(packet.getTypingUser())) return;
            friend.typing = packet.isTyping() ? System.currentTimeMillis() + 6_000 : 0; // LabyMod forgets it after the same time
        });
        on(PacketServerChatHistoryResponse.class, this::history);
        on(PacketServerChatMessageUpdate.class, this::message);
        on(PacketServerChatReadUpdate.class, packet -> {
            Friend friend = conversation(packet.getConversationId());
            if (friend == null) return;
            friend.read = Math.max(friend.read, packet.getMessageId());
            friend.unread = Math.max(0, packet.getUnreadCount());
        });
        on(PacketServerChatMessageStateUpdate.class, packet -> {
            Friend friend = conversation(packet.getConversationId());
            if (friend != null && packet.getState() == ChatMessageState.READ) friend.seen = Math.max(friend.seen, packet.getUpToMessageId());
        });
        on(PacketServerChatMessageAccepted.class, packet -> pending(packet.getRequestId(), ""));
        on(PacketServerChatRequestFailed.class, packet -> {
            LabyVoice.LOG.warn("LabyMod refused a chat request: {} {}", packet.getOperation(), packet.getReason());
            if (packet.getOperation() != PacketServerChatRequestFailed.Operation.HISTORY) {
                pending(packet.getRequestId(), "ikke sendt: " + switch (packet.getReason()) {
                    case RATE_LIMITED -> "for mange på kort tid";
                    case NOT_FRIENDS -> "I er ikke venner";
                    case MESSAGE_TOO_LONG -> "for lang";
                    default -> packet.getReason();
                });
            } else if (conversation(packet.getConversationId()) instanceof Friend friend) {
                friend.loading = false;
            }
        });
    }

    private <P extends Packet> void on(Class<P> type, Consumer<P> handler) {
        client.on(type, packet -> Minecraft.getInstance().execute(() -> {
            handler.accept(packet);
            version++;
        }));
    }

    private void login(Voice.Login login, Connection connection) {
        if (connection == null) return;
        String hash = connection.getMojangServerIdHash();
        User user = Minecraft.getInstance().getUser();
        try {
            login.join(hash);
            if (client.getConnection() == connection) client.sendPacket(new PacketClientAuthenticateMojang(user.getName(), user.getProfileId(), hash));
        } catch (Exception e) {
            LabyVoice.LOG.error("Minecraft login for LabyMod friends failed", e);
            status = "Minecraft-login fejlede. Genstart spillet";
            connection.close();
        }
    }

    private void result(PacketServerAuthenticateResult packet) {
        LabyVoice.LOG.info("LabyMod friends login: {}", packet.getType());
        if (packet.getType() == PacketServerAuthenticateResult.Type.OK) {
            people.values().forEach(friend -> { // messages may have been missed while offline
                friend.messages.clear();
                friend.pending.removeIf(message -> message.status().isEmpty());
                friend.requested = friend.loading = friend.more = false;
            });
            since = System.currentTimeMillis();
            shared = "";
            sharedAt = 0;
            typingTo = null;
            authenticated = client.getConnection() != null;
            for (Topic topic : new Topic[]{Topic.FRIENDS, Topic.CONVERSATIONS, Topic.CHATS}) client.subscriptions().subscribe(topic);
            return;
        }
        locked = packet.getType() == PacketServerAuthenticateResult.Type.ACCOUNT_LOCKED; // respect it: no reconnect until the game restarts
        status = locked ? "LabyMod har låst denne konto" : "LabyMod afviste login (" + packet.getType() + ")";
        close();
    }

    /** Called every tick: connects when needed. */
    void update() {
        long now = System.currentTimeMillis();
        if (typingTo != null && now - typed > 5_000) typing(null);
        for (Friend friend : people.values()) {
            if (friend.typing == 0 || now < friend.typing) continue;
            friend.typing = 0;
            version++;
        }
        if (client.getConnection() != null) {
            if (now - alive > TIMEOUT) {
                close();
            } else if (authenticated && now - sharedAt > 5_000) { // moving between the parts of a server looks like leaving it
                ServerData server = Talkers.showServer ? Minecraft.getInstance().getCurrentServer() : null;
                share(server == null || server.isLan() ? "" : server.ip);
            }
            return;
        }
        if (locked || now < next) return;
        alive = now;
        next = now + delay;
        delay = Math.min(delay * 2, MAX_DELAY);
        // Off the game thread, because connecting blocks
        Thread.startVirtualThread(() -> {
            try {
                client.connect(host, port);
            } catch (Exception e) { // already logged
                status = "Kunne ikke nå LabyMod, prøver igen snart";
                Minecraft.getInstance().execute(this::disconnected);
            }
        });
    }

    private static PacketClientOptions options() {
        return new PacketClientOptions(Talkers.showServer, UserStatus.ONLINE, TimeZone.getDefault().getID());
    }

    /** Tells friends where you play, when it changed. An empty address is nowhere. */
    private void share(String address) {
        if (address.equals(shared)) return;
        shared = address;
        sharedAt = System.currentTimeMillis();
        ServerAddress server = ServerAddress.parseString(address);
        client.sendPacket(address.isEmpty() ? new PacketClientServerPresenceUpdate("", 0, "", false) : new PacketClientServerPresenceUpdate(server.getHost(), server.getPort(), "", false));
    }

    void showServer(boolean show) {
        Talkers.showServer = show;
        Talkers.save();
        if (!authenticated) return; // sent with the next login
        client.sendPacket(options());
        if (!show) share("");
    }

    /** Called for every change you make to a message, with null when there is nothing left of it. */
    void typing(Friend friend) {
        long now = typed = System.currentTimeMillis();
        if (typingTo != null && typingTo != friend) {
            if (authenticated) client.sendPacket(new PacketClientChatTyping(typingTo.conversation, typingTo.id, false));
            typingTo = null;
        }
        if (friend == null || !authenticated || typingTo == friend && now - typingSent < 3_000) return;
        typingTo = friend;
        typingSent = now;
        client.sendPacket(new PacketClientChatTyping(friend.conversation, friend.id, true));
    }

    void pin(Friend friend) {
        if (!Talkers.pinned.remove(friend.id)) Talkers.pinned.add(friend.id);
        Talkers.save();
        version++;
    }

    void close() {
        Connection connection = client.getConnection();
        if (connection != null) connection.close();
    }

    private void disconnected() {
        for (Friend friend : people.values()) {
            friend.pending.replaceAll(message -> message.status().equals(SENDING) ? new Pending(message.request(), message.text(), "måske ikke sendt") : message);
        }
        version++;
    }

    private Friend friend(UUID id) {
        return people.computeIfAbsent(id, Friend::new);
    }

    /** Null for groups, which are not supported. */
    private Friend conversation(long id) {
        return people.values().stream().filter(friend -> id > 0 && friend.conversation == id).findFirst().orElse(null);
    }

    private void entry(FriendEntry entry) {
        Friend friend = friend(entry.getUuid());
        friend.entry = entry;
        if (entry.getConversationId() > 0) friend.conversation = entry.getConversationId();
    }

    /** Remembers when it is one of yours that the friend has read. */
    private static void seen(Friend friend, ChatMessageEntry message) {
        if (message.getState() == ChatMessageState.READ && !friend.id.equals(message.getSender())) friend.seen = Math.max(friend.seen, message.getId());
    }

    private void conversation(DirectConversation conversation) {
        Friend friend = friend(conversation.getUuid());
        friend.conversation = conversation.getConversationId();
        friend.last = Math.max(friend.last, conversation.getLastMessageId());
        if (conversation.getLastMessageId() > 0) friend.talked = Math.max(friend.talked, conversation.getUpdatedAt());
        friend.read = Math.max(friend.read, conversation.getLastReadMessageId());
        if (conversation.getUnreadCount() >= 0) friend.unread = conversation.getUnreadCount();
        if (friend == viewing) view(friend);
    }

    private void history(PacketServerChatHistoryResponse packet) {
        Friend friend = conversation(packet.getPage().getConversationId());
        if (friend == null) return;
        friend.loading = false;
        friend.more = packet.getPage().hasMoreBefore();
        for (ChatMessageEntry message : packet.getPage().getMessages()) {
            seen(friend, message);
            if (!message.isDeleted()) friend.messages.put(message.getId(), message);
        }
        if (friend == viewing) view(friend);
    }

    private void message(PacketServerChatMessageUpdate packet) {
        ChatMessageEntry message = packet.getMessage();
        Friend friend = conversation(message.getConversationId());
        if (friend == null) return;
        seen(friend, message);
        if (packet.getType() == PacketServerChatMessageUpdate.UpdateType.DELETED) {
            friend.messages.remove(message.getId());
            return;
        }
        if (packet.getType() == PacketServerChatMessageUpdate.UpdateType.EDITED) {
            friend.messages.computeIfPresent(message.getId(), (id, old) -> message);
            return;
        }
        if (friend.messages.put(message.getId(), message) != null) return; // the server can send one twice
        if (friend.id.equals(message.getSender())) {
            friend.typing = 0;
            if (friend == viewing) Look.sound(SoundEvents.BUBBLE_POP, 1, 0.5f);
            else if (friend.entry != null) Look.sound(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.4f, 0.4f);
        }
        if (!friend.id.equals(message.getSender())) {
            friend.pending.stream().filter(sent -> sent.text().equals(text(message))).findFirst().ifPresent(friend.pending::remove);
        } else if (friend == viewing) {
            view(friend);
        } else {
            // The conversation update for this message may have come first and already counted it
            if (message.getId() > friend.last) friend.unread++;
            if (friend.entry != null) MessageToast.show(friend.id, friend.entry.getName(), text(message).replace('\n', ' '));
        }
        friend.last = Math.max(friend.last, message.getId());
        friend.talked = Math.max(friend.talked, message.getCreatedAt());
    }

    private void pending(int request, String status) {
        for (Friend friend : people.values()) {
            friend.pending.replaceAll(message -> message.request() == request ? new Pending(request, message.text(), status) : message);
        }
    }

    /** Why there is no connection. */
    public String status() {
        return status;
    }

    public boolean isAuthenticated() {
        return authenticated;
    }

    /** Pinned friends, then those who are online or wrote to you, then the rest. Each part begins with the one you last wrote with. */
    public List<Friend> list() {
        return people.values().stream().filter(friend -> friend.entry != null)
                .sorted(Comparator.comparing((Friend friend) -> !Talkers.pinned.contains(friend.id)).thenComparing(friend -> !friend.online() && friend.unread == 0)
                        .thenComparing(friend -> -friend.talked)
                        .thenComparing(friend -> friend.entry.getName(), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    /** The open chat, or null. Loads its messages and tells the server they are read. */
    void view(Friend friend) {
        viewing = friend;
        if (friend == null || !authenticated) return;
        if (!friend.requested && friend.conversation > 0) {
            friend.requested = true;
            request(friend, 0);
        }
        long last = Math.max(friend.last, friend.messages.isEmpty() ? 0 : friend.messages.lastKey());
        if (last > friend.read && friend.conversation > 0) {
            friend.read = last;
            client.sendPacket(new PacketClientChatRead(friend.conversation, last));
        }
        friend.unread = 0;
    }

    void older(Friend friend) {
        if (authenticated && friend.more && !friend.loading && !friend.messages.isEmpty()) request(friend, friend.messages.firstKey());
    }

    private void request(Friend friend, long before) {
        friend.loading = true;
        client.sendPacket(new PacketClientChatHistoryRequest(friend.conversation, null, before, PAGE));
    }

    void send(Friend friend, String text) {
        int request = ++requests;
        friend.pending.add(new Pending(request, text, SENDING));
        version++;
        send(friend, request, new ChatMessagePart[]{ChatMessagePart.text(text)}, new String[0]);
    }

    private void send(Friend friend, int request, ChatMessagePart[] parts, String[] pictures) {
        client.sendPacket(new PacketClientChatMessageSend(friend.conversation, friend.conversation > 0 ? null : friend.id, parts, pictures).withRequestId(request));
    }

    /** Uploads a picture or GIF off the game thread, and then sends a message with it. */
    void sendPicture(Friend friend, Callable<Pictures.Upload> source) {
        int request = ++requests, upload = ++requests;
        Connection connection = client.getConnection();
        friend.pending.add(new Pending(request, PICTURE, SENDING));
        version++;
        uploader.execute(() -> {
            String problem = "";
            try {
                String id = upload(connection, upload, source.call());
                Minecraft.getInstance().execute(() -> {
                    if (authenticated && client.getConnection() == connection) send(friend, request, new ChatMessagePart[0], new String[]{id});
                    else pending(request, "ikke sendt");
                });
                return;
            } catch (IllegalArgumentException e) { // the file itself is wrong
                problem = ": " + e.getMessage();
            } catch (Exception e) {
                LabyVoice.LOG.warn("Could not send a picture: {}", e.toString());
            }
            String status = "ikke sendt" + problem;
            Minecraft.getInstance().execute(() -> {
                pending(request, status);
                version++;
            });
        });
    }

    private String upload(Connection connection, int request, Pictures.Upload picture) throws Exception {
        byte[] data = picture.data();
        try {
            for (int from = 0; ; from += CHUNK) {
                int to = Math.min(from + CHUNK, data.length);
                CompletableFuture<PacketServerChatAttachmentUploaded> answer = new CompletableFuture<>();
                uploads.put(request, answer);
                if (!authenticated || client.getConnection() != connection) throw new IOException("disconnected");
                client.sendPacket(new PacketClientChatAttachmentUpload(request, picture.name(), data.length, from, Arrays.copyOfRange(data, from, to), picture.width(), picture.height()));
                PacketServerChatAttachmentUploaded result = answer.get(30, TimeUnit.SECONDS);
                if (result.getError() != null || result.getReceivedBytes() != to) throw new IOException("LabyMod refused it: " + result.getError());
                if (to == data.length) return result.getAttachmentId();
            }
        } finally {
            uploads.remove(request);
        }
    }

    /** Asks for a new address for a picture, because they expire. */
    void renew(String attachment) {
        long now = System.currentTimeMillis();
        if (!authenticated || now - renewed.getOrDefault(attachment, 0L) < 60_000) return;
        renewed.put(attachment, now);
        client.sendPacket(new PacketClientChatAttachmentUrlRequest(attachment));
    }

    /** Adds your reaction, or takes it away again. The screen changes when the server answers. */
    void react(Friend friend, long message, String emoji) {
        ChatMessageEntry entry = friend.messages.get(message);
        if (entry == null || !authenticated) return;
        boolean mine = Stream.of(entry.getReactions()).anyMatch(reaction -> reaction.getEmoji().equals(emoji) && mine(friend, reaction));
        client.sendPacket(new PacketClientChatReactionToggle(friend.conversation, message, emoji, !mine));
    }

    static boolean mine(Friend friend, ChatMessageReactionEntry reaction) {
        return reaction.getUsers() != null && Stream.of(reaction.getUsers()).anyMatch(user -> !user.equals(friend.id));
    }

    static List<ChatAttachmentEntry> pictures(ChatMessageEntry message) {
        return message.getAttachments() == null ? List.of() : Stream.of(message.getAttachments()).filter(file -> file.getType() == ChatAttachmentType.IMAGE).toList();
    }

    /** The message as plain text. */
    static String text(ChatMessageEntry message) {
        return text(message, true);
    }

    /** Without its pictures when they are shown beside it. */
    static String text(ChatMessageEntry message, boolean pictures) {
        Stream<String> parts = message.getParts() == null ? Stream.empty() : Stream.of(message.getParts()).map(part -> switch (part.getType()) {
            case TEXT -> part.getText() == null ? "" : ChatFormatting.stripFormatting(part.getText());
            case LAN_WORLD_INVITE -> "[invitation til verden]";
            case SYSTEM -> "[systembesked]";
            case ATTACHMENT -> ""; // named below
        });
        Stream<String> files = message.getAttachments() == null ? Stream.empty() : Stream.of(message.getAttachments()).map(file -> switch (file.getType()) {
            case IMAGE -> pictures ? PICTURE : "";
            case VIDEO -> "[video]";
            case AUDIO -> "[lyd]";
            case FILE -> "[fil]";
            case CUSTOM -> file.getCustom() != null && "emote".equals(file.getCustom().getType()) ? "[emote]" : "[kan kun ses i LabyMod]";
        });
        return Stream.concat(parts, files).filter(part -> !part.isEmpty()).collect(Collectors.joining(" "));
    }
}
