package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class DebugScreenStateTest {

    public static final class Entries {
        boolean open;

        public boolean isShown() {
            return open;
        }
    }

    public static final class Game {
        public final Entries entries = new Entries();
    }

    public static final class OldGame {
    }

    private static DebugScreenState of(Class<?> client) {
        return DebugScreenState.of(client, List.of("missing", "entries"), List.of("absent", "isShown"));
    }

    @Test
    void followsTheGameUnderWhicheverNameExists() {
        Game game = new Game();
        DebugScreenState state = of(Game.class);

        assertFalse(state.isOpen(game));
        game.entries.open = true;
        assertTrue(state.isOpen(game));
    }

    @Test
    void aGameWithoutSuchEntriesDrawsTheScreenOnlyWhenItIsOpen() {
        assertTrue(of(OldGame.class).isOpen(new OldGame()));
    }

    @Test
    void anUnknownMethodNameKeepsTheLine() {
        DebugScreenState state = DebugScreenState.of(Game.class, List.of("entries"), List.of("absent"));

        assertTrue(state.isOpen(new Game()));
    }
}
