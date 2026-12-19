import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Draws the campus map, the walkway network and the chosen route; also hosts the path editor. */
class MapPanel extends JPanel {

    /** Callbacks into the surrounding window. */
    interface Host {
        void buildingClicked(Building b);   // user clicked a building in navigation mode
        void placementDone();               // a pending building was placed (or placement cancelled)
        void structureChanged();            // nodes/buildings/edges changed in the editor
        void geometryChanged();             // a node is being dragged
        void status(String message);
    }

    private static final Color MAROON = new Color(128, 0, 0);

    private final CampusGraph graph;
    private final Host host;
    private Image mapImage;

    private Building from, to;
    private CampusGraph.Route route;
    private boolean showNetwork;
    private double progress = 1.0;
    private Timer animation;

    private boolean editMode;
    private Node selected, dragging, pendingClick;
    private boolean dragMoved;
    private boolean calibrating;
    private Node calibA;
    private String placing; // name of a pending building armed for placement, or null

    MapPanel(CampusGraph graph, Host host) {
        this.graph = graph;
        this.host = host;
        setBackground(new Color(30, 30, 30));
        try {
            mapImage = ImageIO.read(CampusGraph.locate("campus_map.png"));
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("Could not load campus_map.png");
        }

        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (editMode) editPress(e);
                else navigationPress(e);
            }

            @Override public void mouseReleased(MouseEvent e) {
                if (editMode) editRelease();
            }
        });
        addMouseMotionListener(new MouseAdapter() {
            @Override public void mouseDragged(MouseEvent e) {
                if (!editMode || dragging == null) return;
                dragging.x = (int) Math.max(0, Math.min(CampusGraph.WIDTH, toModelX(e.getX())));
                dragging.y = (int) Math.max(0, Math.min(CampusGraph.HEIGHT, toModelY(e.getY())));
                dragMoved = true;
                graph.rebuildWeights();
                host.geometryChanged();
                repaint();
            }

            @Override public void mouseMoved(MouseEvent e) {
                setCursor(Cursor.getPredefinedCursor(nodeAt(e.getX(), e.getY(), editMode) != null
                        ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            }
        });
    }

    // ------------------------------------------------------------ public API

    void setSelection(Building from, Building to) {
        this.from = from;
        this.to = to;
        repaint();
    }

    void setRoute(CampusGraph.Route route, boolean animate) {
        this.route = route;
        if (animation != null) animation.stop();
        if (route == null || !animate) {
            progress = 1.0;
        } else {
            progress = 0.0;
            animation = new Timer(15, ae -> {
                progress += 0.02;
                if (progress >= 1.0) {
                    progress = 1.0;
                    animation.stop();
                }
                repaint();
            });
            animation.start();
        }
        repaint();
    }

    void setShowNetwork(boolean show) {
        showNetwork = show;
        repaint();
    }

    void setEditMode(boolean on) {
        editMode = on;
        selected = null;
        dragging = null;
        calibrating = false;
        calibA = null;
        repaint();
    }

    /** Arms a building name: the next click on empty map places its entrance. */
    void setPlacing(String buildingName) {
        placing = buildingName;
        if (buildingName != null) host.status("Click the map where <b>" + buildingName + "</b>'s entrance is.");
    }

    void deselect() {
        if (placing != null) {
            placing = null;
            host.placementDone();
        }
        selected = null;
        calibrating = false;
        calibA = null;
        repaint();
    }

    void startCalibration() {
        calibrating = true;
        calibA = null;
        host.status("Calibrate: click the first of two nodes whose real distance you know.");
        repaint();
    }

    /** Building of the currently selected node, or null. */
    Building selectedBuilding() {
        return selected == null ? null : selected.building;
    }

    // ------------------------------------------------------ coordinate mapping

    private double scale() {
        return Math.min(getWidth() / CampusGraph.WIDTH, getHeight() / CampusGraph.HEIGHT);
    }

    private double offsetX() {
        return (getWidth() - CampusGraph.WIDTH * scale()) / 2;
    }

    private double offsetY() {
        return (getHeight() - CampusGraph.HEIGHT * scale()) / 2;
    }

    private double toModelX(int px) {
        return (px - offsetX()) / scale();
    }

    private double toModelY(int py) {
        return (py - offsetY()) / scale();
    }

    private int sx(Node n) {
        return (int) (offsetX() + n.x * scale());
    }

    private int sy(Node n) {
        return (int) (offsetY() + n.y * scale());
    }

    private Node nodeAt(int mx, int my, boolean includeWaypoints) {
        Node best = null;
        double bestDist = editMode ? 12 : 18;
        for (Node n : graph.nodes) {
            if (!includeWaypoints && !n.isEntrance()) continue;
            double d = Math.hypot(sx(n) - mx, sy(n) - my);
            if (d < bestDist) {
                bestDist = d;
                best = n;
            }
        }
        return best;
    }

    // ------------------------------------------------------------- navigation

    private void navigationPress(MouseEvent e) {
        Node hit = nodeAt(e.getX(), e.getY(), false);
        if (hit != null) host.buildingClicked(hit.building);
    }

    // ----------------------------------------------------------------- editor

    private void editPress(MouseEvent e) {
        Node hit = nodeAt(e.getX(), e.getY(), true);

        if (calibrating) {
            if (hit == null) return;
            if (calibA == null) {
                calibA = hit;
                host.status("Calibrate: now click the second node.");
            } else if (hit != calibA) {
                Node first = calibA;
                calibrating = false;
                calibA = null;
                calibrate(first, hit);
            }
            repaint();
            return;
        }

        if (SwingUtilities.isRightMouseButton(e)) {
            if (hit != null) {
                graph.removeNode(hit);
                if (selected == hit) selected = null;
                host.structureChanged();
            }
            repaint();
            return;
        }

        if (hit != null) {
            dragging = hit;
            pendingClick = hit;
            dragMoved = false;
            return;
        }

        double mx = toModelX(e.getX()), my = toModelY(e.getY());
        if (mx < 0 || my < 0 || mx > CampusGraph.WIDTH || my > CampusGraph.HEIGHT) return;

        Node created;
        if (placing != null) {
            created = graph.addEntrance(graph.buildingOrNew(placing), (int) mx, (int) my);
            placing = null;
            host.placementDone();
        } else if (e.isShiftDown()) {
            Building b = askBuilding();
            if (b == null) return;
            created = graph.addEntrance(b, (int) mx, (int) my);
        } else {
            created = graph.addWaypoint((int) mx, (int) my);
        }
        if (selected != null) graph.connect(selected, created);
        selected = created;
        host.structureChanged();
        repaint();
    }

    private void editRelease() {
        if (dragging != null && !dragMoved && pendingClick == dragging) {
            // a plain click: connect (or disconnect) the selected node and this one, then select this one
            if (selected != null && selected != dragging) {
                if (graph.isConnected(selected, dragging)) graph.disconnect(selected, dragging);
                else graph.connect(selected, dragging);
                host.structureChanged();
            }
            selected = dragging;
        } else if (dragMoved) {
            host.structureChanged();
        }
        dragging = null;
        pendingClick = null;
        repaint();
    }

    /** Asks for a building name; an existing name adds another entrance to that building. */
    private Building askBuilding() {
        List<String> names = new ArrayList<>();
        for (Building b : graph.buildings()) names.add(b.name);
        JComboBox<String> box = new JComboBox<>(names.toArray(new String[0]));
        box.setEditable(true);
        box.setSelectedItem("");
        int answer = JOptionPane.showConfirmDialog(this,
                new Object[]{"Building name (pick one to add another entrance, or type a new name):", box},
                "Add building entrance", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        Object item = box.getEditor().getItem();
        String name = item == null ? "" : item.toString().trim();
        if (answer != JOptionPane.OK_OPTION || name.isEmpty()) return null;
        return graph.buildingOrNew(name);
    }

    private void calibrate(Node a, Node b) {
        double pixels = Math.hypot(a.x - b.x, a.y - b.y);
        String input = JOptionPane.showInputDialog(this, "Real straight-line distance between \"" + a.name
                + "\" and \"" + b.name + "\" in meters:");
        try {
            double meters = Double.parseDouble(input.trim());
            if (meters <= 0 || pixels < 1) throw new NumberFormatException();
            graph.metersPerPixel = meters / pixels;
            graph.calibrated = true;
            host.status(String.format("Scale set: %.3f m/pixel. Save to keep it.", graph.metersPerPixel));
            host.structureChanged();
        } catch (NullPointerException | NumberFormatException ex) {
            host.status("Calibration cancelled.");
        }
    }

    // ---------------------------------------------------------------- painting

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g;
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

        if (mapImage != null) {
            g2.drawImage(mapImage, (int) offsetX(), (int) offsetY(),
                    (int) (CampusGraph.WIDTH * scale()), (int) (CampusGraph.HEIGHT * scale()), this);
        }

        if (showNetwork || editMode) {
            g2.setStroke(new BasicStroke(1));
            g2.setColor(new Color(0, 255, 255, 150));
            for (Node n : graph.nodes) {
                for (Edge e : n.adjacencies) g2.drawLine(sx(n), sy(n), sx(e.target), sy(e.target));
            }
        }

        if (route != null && route.path.size() > 1) {
            g2.setStroke(new BasicStroke(5, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(new Color(255, 50, 50));
            drawAnimatedPath(g2);
        }

        for (Node n : graph.nodes) {
            if (n.isEntrance()) continue;
            if (!showNetwork && !editMode) continue;
            g2.setColor(Color.YELLOW);
            g2.fillOval(sx(n) - 3, sy(n) - 3, 6, 6);
            g2.setColor(Color.CYAN);
            g2.setFont(new Font("SansSerif", Font.PLAIN, 10));
            g2.drawString(n.name, sx(n) + 8, sy(n) + 3);
        }

        for (Building b : graph.buildings()) {
            Color c = b == from ? new Color(40, 190, 60) : b == to ? new Color(230, 40, 40) : MAROON;
            for (Node n : b.entrances) {
                g2.setColor(Color.WHITE);
                g2.fillOval(sx(n) - 7, sy(n) - 7, 14, 14);
                g2.setColor(c);
                g2.fillOval(sx(n) - 6, sy(n) - 6, 12, 12);
            }
            drawLabel(g2, b);
        }

        if (editMode) {
            g2.setStroke(new BasicStroke(2));
            g2.setColor(Color.MAGENTA);
            if (selected != null) g2.drawOval(sx(selected) - 10, sy(selected) - 10, 20, 20);
            g2.setColor(Color.ORANGE);
            if (calibA != null) g2.drawOval(sx(calibA) - 10, sy(calibA) - 10, 20, 20);
            drawBanner(g2, calibrating
                    ? "CALIBRATING: click two nodes with a known real distance"
                    : "EDIT: click=add/connect  drag=move  right-click=delete  Shift+click=add building entrance  Esc=deselect");
        }
    }

    private void drawLabel(Graphics2D g2, Building b) {
        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        int width = g2.getFontMetrics().stringWidth(b.name);
        int x = (int) (offsetX() + b.centerX() * scale()) + 12;
        int y = (int) (offsetY() + b.centerY() * scale()) + 5;
        if (x + width > getWidth() - 4) x = (int) (offsetX() + b.centerX() * scale()) - 12 - width; // keep it on screen
        g2.setColor(new Color(0, 0, 0, 200));
        g2.drawString(b.name, x + 1, y + 1);
        g2.setColor(Color.WHITE);
        g2.drawString(b.name, x, y);
    }

    private void drawBanner(Graphics2D g2, String text) {
        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        g2.setColor(Color.BLACK);
        g2.fillRect(10, 10, g2.getFontMetrics().stringWidth(text) + 20, 26);
        g2.setColor(Color.ORANGE);
        g2.drawString(text, 20, 28);
    }

    private void drawAnimatedPath(Graphics2D g2) {
        int segments = route.path.size() - 1;
        double reach = progress * segments;
        for (int i = 0; i < segments; i++) {
            Node u = route.path.get(i), v = route.path.get(i + 1);
            int x1 = sx(u), y1 = sy(u), x2 = sx(v), y2 = sy(v);
            if (i < (int) reach) {
                g2.drawLine(x1, y1, x2, y2);
            } else if (i == (int) reach) {
                double f = reach - i;
                g2.drawLine(x1, y1, (int) (x1 + (x2 - x1) * f), (int) (y1 + (y2 - y1) * f));
            }
        }
    }
}
