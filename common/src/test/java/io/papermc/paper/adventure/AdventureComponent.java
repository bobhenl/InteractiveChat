package io.papermc.paper.adventure;

import net.kyori.adventure.text.Component;

/**
 * Stands in for Paper's wrapper: same class name and accessor. Its equals and hashCode run the deep conversion on a
 * real server, so here they fail the test if anything calls them.
 */
public final class AdventureComponent {

    private final Component adventure;

    public AdventureComponent(Component adventure) {
        this.adventure = adventure;
    }

    public Component adventure$component() {
        return adventure;
    }

    @Override
    public boolean equals(Object other) {
        throw new AssertionError("wrapper equals runs the conversion");
    }

    @Override
    public int hashCode() {
        throw new AssertionError("wrapper hashCode runs the conversion");
    }

}
