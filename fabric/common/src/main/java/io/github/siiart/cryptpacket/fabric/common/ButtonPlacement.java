package io.github.siiart.cryptpacket.fabric.common;

import java.util.List;

/**
 * Where to put a button in the top right corner of a screen that other mods may have put buttons on too. The button
 * keeps the corner when it is free; otherwise it moves left until it is clear of what is in its way.
 */
public final class ButtonPlacement {

    /** The space left between the button and what it has moved away from. */
    static final int GAP = 4;

    private ButtonPlacement() {
    }

    public record Box(int x, int y, int width, int height) {

        boolean intersects(Box other) {
            return x < other.x + other.width && other.x < x + width && y < other.y + other.height
                    && other.y < y + height;
        }
    }

    public record Position(int x, int y) {
    }

    /**
     * @param screenWidth the width of the screen
     * @param width the size of the button
     * @param height the size of the button
     * @param margin the distance of the button from the top and the right edge when it keeps the corner
     * @param minX the button is not moved further left than this (the title of the screen is in the middle)
     * @param others what else is on the screen; boxes that are not in the way are fine to include
     * @return the corner when nothing is in the way, or the free place nearest to the corner that is not left of
     *         {@code minX}, or the corner again (overlapping) when there is none
     */
    public static Position place(int screenWidth, int width, int height, int margin, int minX, List<Box> others) {
        Position corner = new Position(screenWidth - width - margin, margin);
        int x = corner.x();
        // Each round moves left past at least one more box, so the rounds are bounded by their number.
        for (int round = 0; round <= others.size(); round++) {
            Box button = new Box(x - GAP / 2, margin - GAP / 2, width + GAP, height + GAP);
            int blockedAt = Integer.MAX_VALUE;
            for (Box other : others) {
                if (button.intersects(other)) {
                    blockedAt = Math.min(blockedAt, other.x());
                }
            }
            if (blockedAt == Integer.MAX_VALUE) {
                return new Position(x, margin);
            }
            x = blockedAt - GAP - width;
            if (x < minX) {
                return corner;
            }
        }
        return corner;
    }
}
