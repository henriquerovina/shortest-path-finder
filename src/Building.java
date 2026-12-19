import java.util.ArrayList;
import java.util.List;

/** A destination students can choose. Reachable through any of its entrances. */
class Building {
    String name;
    final List<Node> entrances = new ArrayList<>();

    Building(String name) {
        this.name = name;
    }

    /** Centre of the entrances, used to place the label on the map. */
    double centerX() {
        return entrances.stream().mapToInt(n -> n.x).average().orElse(0);
    }

    double centerY() {
        return entrances.stream().mapToInt(n -> n.y).average().orElse(0);
    }

    @Override
    public String toString() {
        return name;
    }
}
