package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The game's debug screen classes are stood in for by the ones below. */
class DebugEntriesTest {

    public record Id(String namespace, String path) {
        public static Id of(String namespace, String path) {
            return new Id(namespace, path);
        }
    }

    public enum Status {
        ALWAYS_ON, IN_OVERLAY, NEVER
    }

    public static final class Displayer {
        final List<String> priority = new ArrayList<>();
        final List<String> other = new ArrayList<>();

        public void addPriorityLine(String line) {
            priority.add(line);
        }

        public void addLine(String line) {
            other.add(line);
        }
    }

    public interface Entry {
        void display(Displayer displayer, Object level, Object clientChunk, Object serverChunk);

        default boolean isAllowed(boolean reducedInfo) {
            return !reducedInfo;
        }

        default String category() {
            return "text";
        }
    }

    public static final class Registry {
        static final Map<Id, Object> PROFILES = Map.of();
        private static final Map<Id, Object> BY_ID = new HashMap<>(Map.of(new Id("minecraft", "fps"), "fps"));
    }

    public static final class EntryList {
        private Map<Id, Status> statuses = new HashMap<>();
    }

    private static final Id ID = new Id("cryptpacket", "network_encryption");

    private Optional<String> line = Optional.of("CryptPacket: Encrypted");

    private DebugEntries entries(String registry) {
        DebugEntries.Names names = new DebugEntries.Names(List.of("no.such.Class", registry),
                List.of(Entry.class.getName()), List.of(Status.class.getName()), List.of("absent", "addPriorityLine"));
        return new DebugEntries(names, getClass().getClassLoader(), () -> line);
    }

    @BeforeEach
    void forgetTheEntry() {
        Registry.BY_ID.remove(ID);
    }

    private static Entry registered() {
        return (Entry) Registry.BY_ID.get(ID);
    }

    @Test
    void registersAnEntryThatShowsTheLine() {
        entries(Registry.class.getName()).onRebuild(new EntryList());
        Displayer displayer = new Displayer();

        registered().display(displayer, null, null, null);

        assertEquals(List.of("CryptPacket: Encrypted"), displayer.priority);
        assertEquals(List.of(), displayer.other);
        assertTrue(registered().isAllowed(true));
        assertEquals("text", registered().category());
    }

    @Test
    void anEntryWithoutAConnectionShowsNothing() {
        line = Optional.empty();
        entries(Registry.class.getName()).onRebuild(new EntryList());
        Displayer displayer = new Displayer();

        registered().display(displayer, null, null, null);

        assertEquals(List.of(), displayer.priority);
    }

    @Test
    void theEntryIsShownWithF3UntilThePlayerChoosesOtherwise() {
        DebugEntries entries = entries(Registry.class.getName());
        EntryList list = new EntryList();

        entries.onRebuild(list);
        assertEquals(Status.IN_OVERLAY, list.statuses.get(ID));

        list.statuses.put(ID, Status.NEVER);
        entries.onRebuild(list);
        assertEquals(Status.NEVER, list.statuses.get(ID));

        // Another profile has a new map.
        list.statuses = new HashMap<>();
        entries.onRebuild(list);
        assertEquals(Status.IN_OVERLAY, list.statuses.get(ID));
    }

    @Test
    void rebuildingKeepsTheSameEntry() {
        DebugEntries entries = entries(Registry.class.getName());
        entries.onRebuild(new EntryList());
        Entry first = registered();

        entries.onRebuild(new EntryList());

        assertTrue(first == registered());
    }

    @Test
    void knowsWhetherTheGameHasEntries() {
        assertTrue(entries(Registry.class.getName()).gameHasEntries());
        assertFalse(entries("no.such.Either").gameHasEntries());
    }

    @Test
    void aGameThatDoesNotFitIsLeftAlone() {
        EntryList list = new EntryList();

        // No map of entries in this class.
        entries(Id.class.getName()).onRebuild(list);

        assertTrue(list.statuses.isEmpty());
    }
}
