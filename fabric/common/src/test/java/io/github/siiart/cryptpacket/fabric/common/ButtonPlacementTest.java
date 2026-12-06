package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.siiart.cryptpacket.fabric.common.ButtonPlacement.Box;
import io.github.siiart.cryptpacket.fabric.common.ButtonPlacement.Position;
import java.util.List;
import org.junit.jupiter.api.Test;

class ButtonPlacementTest {

    private static final int SCREEN = 600;
    private static final int WIDTH = 90;
    private static final int HEIGHT = 20;
    private static final int MARGIN = 6;
    private static final int MIN_X = SCREEN / 2 + 56;
    private static final Position CORNER = new Position(SCREEN - WIDTH - MARGIN, MARGIN);

    private static Position place(Box... others) {
        return ButtonPlacement.place(SCREEN, WIDTH, HEIGHT, MARGIN, MIN_X, List.of(others));
    }

    @Test
    void anEmptyScreenKeepsTheCorner() {
        assertEquals(CORNER, place());
    }

    @Test
    void widgetsThatAreNotInTheRowDoNotMatter() {
        // The server list, which fills the middle of the screen, and the buttons along the bottom.
        assertEquals(CORNER, place(new Box(0, 32, SCREEN, 300), new Box(300, 340, 100, 20)));
    }

    @Test
    void aButtonOfAnotherModUnderTheCornerMakesItMoveLeftOfIt() {
        Box other = new Box(CORNER.x() + 30, 6, 60, 20);
        Position moved = place(other);

        assertEquals(other.x() - ButtonPlacement.GAP - WIDTH, moved.x());
        assertEquals(MARGIN, moved.y());
    }

    @Test
    void aSmallButtonThatOnlyTouchesTheEdgeIsStillAvoided() {
        // 20 wide at the right edge, as mods put their icon buttons.
        Box icon = new Box(SCREEN - 26, 6, 20, 20);
        Position moved = place(icon);

        assertEquals(icon.x() - ButtonPlacement.GAP - WIDTH, moved.x());
    }

    @Test
    void severalButtonsInARowAreAllPassed() {
        Box first = new Box(SCREEN - 26, 6, 20, 20);
        Box second = new Box(SCREEN - 50, 6, 20, 20);
        Box third = new Box(SCREEN - 74, 6, 20, 20);
        Position moved = place(third, first, second);

        assertEquals(third.x() - ButtonPlacement.GAP - WIDTH, moved.x());
    }

    @Test
    void aGapBetweenButtonsLargeEnoughForTheButtonIsUsedOnlyIfItFits() {
        // A free space of 100 between two widgets takes the button of 90 plus the gaps.
        Box right = new Box(SCREEN - 20, 6, 20, 20);
        Box left = new Box(right.x() - ButtonPlacement.GAP - WIDTH - ButtonPlacement.GAP - 40, 6, 40, 20);
        Position moved = place(right, left);

        assertEquals(right.x() - ButtonPlacement.GAP - WIDTH, moved.x());
    }

    @Test
    void whenThereIsNoRoomLeftOfTheTitleTheCornerIsKept() {
        // Moving past this box would put the button over the title in the middle.
        Box wide = new Box(MIN_X, 6, SCREEN - MIN_X, 20);
        assertEquals(CORNER, place(wide));
    }

    @Test
    void aBoxBelowTheRowIsNotInTheWay() {
        assertEquals(CORNER, place(new Box(CORNER.x(), 40, 90, 20)));
    }
}
