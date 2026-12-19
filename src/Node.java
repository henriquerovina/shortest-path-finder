import java.util.ArrayList;
import java.util.List;

/** A directed half of an undirected walkway segment; weight is in map pixels. */
class Edge {
    final Node target;
    final double weight;
    /** True for a shortcut through a building: only used when the user allows cutting through buildings. */
    final boolean indoor;

    Edge(Node target, double weight) {
        this(target, weight, false);
    }

    Edge(Node target, double weight, boolean indoor) {
        this.target = target;
        this.weight = weight;
        this.indoor = indoor;
    }
}

/** A point on the walkway network: either a plain waypoint or an entrance of a building. */
class Node {
    final String name;          // unique id, also used in the data file
    int x, y;                   // position in map coordinates (see CampusGraph.WIDTH/HEIGHT)
    Building building;          // null for a waypoint
    List<Edge> adjacencies = new ArrayList<>();

    // Scratch state for Dijkstra
    double dist = Double.POSITIVE_INFINITY;
    Node prev;

    Node(String name, int x, int y) {
        this.name = name;
        this.x = x;
        this.y = y;
    }

    boolean isEntrance() {
        return building != null;
    }
}
