package dev.hoennascension.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Historial local de pagos observados por el cliente. */
public final class PaymentLedger {
    public static final String SENT = "sent";
    public static final String RECEIVED = "received";
    public static final String PENDING = "pending";
    public static final String CONFIRMED = "confirmed";
    public static final String FAILED = "failed";
    public static final String UNCONFIRMED = "unconfirmed";
    private static final int MAX_ENTRIES = 500;
    private static final int MAX_NOTE_LENGTH = 240;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type ENTRY_LIST = new TypeToken<List<Entry>>() {}.getType();
    private static final Logger LOGGER = Logger.getLogger("hoennascension");
    private static final Pattern[] RECEIVED_PATTERNS = {
            Pattern.compile("^(?<player>[A-Za-z0-9_.]{2,16})\\s+(?:sent|paid|transferred) you\\s+(?:\\$\\s*)?(?<amount>\\d{1,3}(?:[,.]\\d{3})+|\\d+)(?:\\s+(?:pok[eé]d[oó]lares?|pokedollars?))?[.!]?$",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),
            Pattern.compile("^(?:has recibido|recibiste)\\s+(?<amount>\\d{1,3}(?:[,.]\\d{3})+|\\d+)\\s+(?:pok[eé]d[oó]lares?|pokedollars?)\\s+(?:de|por)\\s+(?<player>[A-Za-z0-9_.]{2,16})[.!]?$",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),
            Pattern.compile("^(?<player>[A-Za-z0-9_.]{2,16})\\s+te ha enviado\\s+(?<amount>\\d{1,3}(?:[,.]\\d{3})+|\\d+)(?:\\s+(?:pok[eé]d[oó]lares?|pokedollars?))?[.!]?$",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
    };
    private static final List<Entry> ENTRIES = new ArrayList<>();

    private PaymentLedger() {}

    public static final class Entry {
        public String id;
        public long time;
        public String direction;
        public String status;
        public String peer;
        public long amount;
        public String note = "";

        public Entry() {}
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("hoennascension").resolve("payments.json");
    }

    public static void load() {
        try {
            if (!Files.exists(file())) return;
            List<Entry> loaded = GSON.fromJson(Files.readString(file()), ENTRY_LIST);
            ENTRIES.clear();
            if (loaded != null) {
                for (Entry entry : loaded) {
                    if (valid(entry)) ENTRIES.add(entry);
                }
                trim();
            }
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Could not load payment history", e);
        }
    }

    private static boolean valid(Entry entry) {
        return entry != null && entry.id != null && entry.time > 0
                && (SENT.equals(entry.direction) || RECEIVED.equals(entry.direction))
                && (PENDING.equals(entry.status) || CONFIRMED.equals(entry.status)
                || FAILED.equals(entry.status) || UNCONFIRMED.equals(entry.status))
                && entry.peer != null && !entry.peer.isBlank() && entry.amount > 0;
    }

    private static void trim() {
        while (ENTRIES.size() > MAX_ENTRIES) ENTRIES.remove(0);
    }

    private static Entry add(String direction, String status, String peer, long amount) {
        Entry entry = new Entry();
        entry.id = UUID.randomUUID().toString();
        entry.time = System.currentTimeMillis();
        entry.direction = direction;
        entry.status = status;
        entry.peer = peer;
        entry.amount = amount;
        ENTRIES.add(entry);
        trim();
        saveQuietly();
        return entry;
    }

    public static String addOutgoing(String peer, long amount) {
        if (peer == null || peer.isBlank() || amount <= 0) return null;
        return add(SENT, PENDING, peer, amount).id;
    }

    /** Registra solo notificaciones de recepción con contraparte e importe inequívocos. */
    public static void detectIncoming(String message) {
        if (message == null) return;
        for (Pattern pattern : RECEIVED_PATTERNS) {
            Matcher matcher = pattern.matcher(message.trim());
            if (!matcher.matches()) continue;
            try {
                long amount = Long.parseLong(matcher.group("amount").replace(",", "").replace(".", ""));
                String peer = matcher.group("player");
                if (amount > 0) add(RECEIVED, CONFIRMED, peer, amount);
            } catch (NumberFormatException ignored) {
                // Ignore amounts that cannot be represented without guessing.
            }
            return;
        }
    }

    public static void updateStatus(String id, String status) {
        if (id == null || !(PENDING.equals(status) || CONFIRMED.equals(status)
                || FAILED.equals(status) || UNCONFIRMED.equals(status))) return;
        for (Entry entry : ENTRIES) {
            if (id.equals(entry.id) && PENDING.equals(entry.status)) {
                entry.status = status;
                saveQuietly();
                return;
            }
        }
    }

    public static boolean updateNote(String id, String note) throws IOException {
        if (id == null) return false;
        for (Entry entry : ENTRIES) {
            if (id.equals(entry.id)) {
                entry.note = note == null ? "" : note.substring(0, Math.min(note.length(), MAX_NOTE_LENGTH));
                save();
                return true;
            }
        }
        return false;
    }

    public static List<Entry> entries() {
        List<Entry> copy = new ArrayList<>(ENTRIES);
        Collections.reverse(copy);
        return copy;
    }

    private static void saveQuietly() {
        try {
            save();
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Could not save payment history", e);
        }
    }

    private static void save() throws IOException {
        Files.createDirectories(file().getParent());
        Files.writeString(file(), GSON.toJson(ENTRIES));
    }

    /** Writes a user-requested CSV export beside the local payment history. */
    public static Path exportCsv() throws IOException {
        Path target = file().resolveSibling("payments.csv");
        StringBuilder csv = new StringBuilder("date,direction,status,counterparty,amount,note\r\n");
        for (Entry entry : entries()) {
            csv.append(csv(Instant.ofEpochMilli(entry.time).toString())).append(',')
                    .append(csv(entry.direction)).append(',')
                    .append(csv(entry.status)).append(',')
                    .append(csv(entry.peer)).append(',')
                    .append(entry.amount).append(',')
                    .append(csv(entry.note)).append("\r\n");
        }
        Files.createDirectories(target.getParent());
        Files.writeString(target, csv);
        return target;
    }

    private static String csv(String value) {
        String safe = value == null ? "" : value;
        String leading = safe.stripLeading();
        if (!leading.isEmpty() && "=+-@".indexOf(leading.charAt(0)) >= 0) safe = "'" + safe;
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}
