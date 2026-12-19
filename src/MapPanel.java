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

    private static final Color ROUTE_BLUE = new Color(30, 107, 255);
    private static final double MAX_ZOOM = 6;

    private final CampusGraph graph;
    private final Host host;
    private Image mapImage;

    private Building from, to;
    private CampusGraph.Route route;
    private boolean showNetwork;
    private double progress = 1.0;
    private Timer animation;

    private boolean editMode;
    private boolean panStartedOnEmpty;
    private Node selected, dragging, pendingClick;
    private boolean dragMoved;
    private boolean calibrating;
    private Node calibA;
    private String placing; // name of a pending building armed for placement, or null

    // view: zoom (1 = whole map fits) and pan offset in screen pixels
    private double zoom = 1, panX = 0, panY = 0;
    private boolean panning;
    private int lastX, lastY;
    private Building hover;
    private final Rectangle[] zoomButtons = {new Rectangle(), new Rectangle(), new Rectangle()}; // +, -, fit

    MapPanel(CampusGraph graph, Host host) {
        this.graph = graph;
        this.host = host;

        try {
            mapImage = ImageIO.read(CampusGraph.locate("campus_map.png"));
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("Could not load campus_map.png");
        }

        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                lastX = e.getX();
                lastY = e.getY();
                for (int i = 0; i < zoomButtons.length; i++) {
                    if (zoomButtons[i].contains(e.getPoint())) {
                        if (i == 0) zoomAt(getWidth() / 2, getHeight() / 2, 1.4);
                        else if (i == 1) zoomAt(getWidth() / 2, getHeight() / 2, 1 / 1.4);
                        else resetView();
                        return;
                    }
                }
                if (editMode) {
                    if (zoom > 1 && (e.isAltDown() || SwingUtilities.isMiddleMouseButton(e))) panning = true;
                    else editPress(e);
                } else {
                    navigationPress(e);
                }
            }

            @Override public void mouseReleased(MouseEvent e) {
                panning = false;
                setCursor(Cursor.getDefaultCursor());
                if (editMode) editRelease();
            }

            @Override public void mouseExited(MouseEvent e) {
                if (hover != null) {
                    hover = null;
                    repaint();
                }
            }
        });
        addMouseWheelListener(e -> zoomAt(e.getX(), e.getY(), Math.exp(-e.getPreciseWheelRotation() * 0.12)));
        addMouseMotionListener(new MouseAdapter() {
            @Override public void mouseDragged(MouseEvent e) {
                if (!editMode && !panning && panStartedOnEmpty && zoom > 1) { // a plain drag on empty map pans it, once zoomed in
                    panning = true;
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                }
                if (panning) {
                    panX += e.getX() - lastX;
                    panY += e.getY() - lastY;
                    lastX = e.getX();
                    lastY = e.getY();
                    clampPan();
                    repaint();
                    return;
                }
                if (!editMode || dragging == null) return;
                dragging.x = (int) Math.max(0, Math.min(CampusGraph.WIDTH, toModelX(e.getX())));
                dragging.y = (int) Math.max(0, Math.min(CampusGraph.HEIGHT, toModelY(e.getY())));
                dragMoved = true;
                graph.rebuildWeights();
                host.geometryChanged();
                repaint();
            }

            @Override public void mouseMoved(MouseEvent e) {
                Node n = nodeAt(e.getX(), e.getY(), editMode);
                boolean overButton = false;
                for (Rectangle r : zoomButtons) if (r.contains(e.getPoint())) overButton = true;
                setCursor(Cursor.getPredefinedCursor(n != null || overButton ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                Building h = editMode || n == null ? null : n.building;
                if (h != hover) {
                    hover = h;
                    repaint();
                }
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

    private double fitScale() {
        return Math.min(getWidth() / CampusGraph.WIDTH, getHeight() / CampusGraph.HEIGHT);
    }

    private double scale() {
        return fitScale() * zoom;
    }

    private double offsetX() {
        return (getWidth() - CampusGraph.WIDTH * scale()) / 2 + panX;
    }

    private double offsetY() {
        return (getHeight() - CampusGraph.HEIGHT * scale()) / 2 + panY;
    }

    /** Zooms by {@code factor}, keeping the map point under (mx, my) where it is. */
    private void zoomAt(int mx, int my, double factor) {
        double mxModel = toModelX(mx), myModel = toModelY(my);
        zoom = Math.max(1, Math.min(MAX_ZOOM, zoom * factor));
        panX = mx - (getWidth() - CampusGraph.WIDTH * scale()) / 2 - mxModel * scale();
        panY = my - (getHeight() - CampusGraph.HEIGHT * scale()) / 2 - myModel * scale();
        clampPan();
        repaint();
    }

    void resetView() {
        zoom = 1;
        panX = 0;
        panY = 0;
        repaint();
    }

    /** Keeps the map still at 1x and stops it being dragged past its edges when zoomed in. */
    private void clampPan() {
        // the map only moves when it is bigger than the window, and never past its own edges
        double overX = Math.max(0, (CampusGraph.WIDTH * scale() - getWidth()) / 2);
        double overY = Math.max(0, (CampusGraph.HEIGHT * scale() - getHeight()) / 2);
        panX = Math.max(-overX, Math.min(overX, panX));
        panY = Math.max(-overY, Math.min(overY, panY));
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
        panStartedOnEmpty = hit == null;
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
        setBackground(Theme.mapBg());
        g.setColor(Theme.mapBg());
        g.fillRect(0, 0, getWidth(), getHeight());
        Graphics2D g2 = (Graphics2D) g;
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

        if (mapImage != null) {
            g2.drawImage(mapImage, (int) offsetX(), (int) offsetY(),
                    (int) (CampusGraph.WIDTH * scale()), (int) (CampusGraph.HEIGHT * scale()), this);
        }

        if (showNetwork || editMode) {
            g2.setStroke(new BasicStroke(1));
            g2.setColor(new Color(0, 255, 255, 150));
            for (Node n : graph.nodes) {
                for (Edge e : n.adjacencies) if (!e.indoor) g2.drawLine(sx(n), sy(n), sx(e.target), sy(e.target));
            }
            // shortcuts through buildings: dashed orange, bright when they are switched on
            g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{4f, 4f}, 0f));
            g2.setColor(graph.allowShortcuts ? new Color(255, 150, 0, 220) : new Color(255, 150, 0, 90));
            for (Node n : graph.nodes) {
                for (Edge e : n.adjacencies) if (e.indoor) g2.drawLine(sx(n), sy(n), sx(e.target), sy(e.target));
            }
        }

        if (route != null && route.path.size() > 1) {
            g2.setStroke(new BasicStroke(9, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(new Color(255, 255, 255, 235));
            drawAnimatedPath(g2);
            g2.setStroke(new BasicStroke(5, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(ROUTE_BLUE);
            drawAnimatedPath(g2);
        }

        for (Node n : graph.nodes) {
            if (n.isEntrance()) continue;
            if (!showNetwork && !editMode) continue;
            g2.setColor(Color.YELLOW);
            g2.fillOval(sx(n) - 3, sy(n) - 3, 6, 6);
            if (editMode) {
                g2.setColor(Color.CYAN);
                g2.setFont(new Font("SansSerif", Font.PLAIN, 10));
                g2.drawString(n.name, sx(n) + 8, sy(n) + 3);
            }
        }

        drawBuildings(g2);

        if (editMode) {
            g2.setStroke(new BasicStroke(2));
            g2.setColor(Color.MAGENTA);
            if (selected != null) g2.drawOval(sx(selected) - 10, sy(selected) - 10, 20, 20);
            g2.setColor(Color.ORANGE);
            if (calibA != null) g2.drawOval(sx(calibA) - 10, sy(calibA) - 10, 20, 20);
            drawBanner(g2, calibrating
                    ? "CALIBRATING: click two nodes with a known real distance"
                    : "EDIT: click=add/connect  drag=move  right-click=delete  Shift+click=add entrance  Alt+drag=pan  Esc=deselect");
        } else {
            drawHint(g2, "Click two buildings to plan a walk   \u00B7   scroll to zoom in   \u00B7   drag to pan when zoomed");
        }
        drawZoomButtons(g2);
    }

    /** Markers first, then labels (most important first, skipping any that would overlap). */
    private void drawBuildings(Graphics2D g2) {
        for (Building b : graph.buildings()) {
            boolean special = b == from || b == to;
            Color c = b == from ? Theme.start() : b == to ? Theme.end() : Theme.marker();
            for (Node n : b.entrances) {
                int x = sx(n), y = sy(n);
                int r = special ? 11 : (b == hover ? 9 : 7);
                g2.setColor(new Color(0, 0, 0, 70));
                g2.fillOval(x - r - 1, y - r + 1, 2 * r + 3, 2 * r + 3);
                g2.setColor(Color.WHITE);
                g2.fillOval(x - r - 1, y - r - 1, 2 * r + 2, 2 * r + 2);
                g2.setColor(c);
                g2.fillOval(x - r + 1, y - r + 1, 2 * r - 2, 2 * r - 2);
                if (special) {
                    g2.setColor(Color.WHITE);
                    g2.setFont(new Font("SansSerif", Font.BOLD, 12));
                    String t = b == from ? "A" : "B";
                    FontMetrics fm = g2.getFontMetrics();
                    g2.drawString(t, x - fm.stringWidth(t) / 2, y + (fm.getAscent() - fm.getDescent()) / 2);
                }
            }
        }
        List<Rectangle> taken = new ArrayList<>();
        List<Building> order = new ArrayList<>();
        for (Building b : graph.buildings()) if (b == from || b == to || b == hover) order.add(b);
        for (Building b : graph.buildings()) if (!order.contains(b)) order.add(b);
        for (Building b : order) {
            boolean must = b == from || b == to || b == hover;
            drawLabel(g2, b, must, taken);
        }
    }

    private void drawLabel(Graphics2D g2, Building b, boolean must, List<Rectangle> taken) {
        Font font = new Font("SansSerif", must ? Font.BOLD : Font.PLAIN, 12);
        g2.setFont(font);
        FontMetrics fm = g2.getFontMetrics();
        int width = fm.stringWidth(b.name) + 14, height = fm.getHeight() + 2;
        int cx = (int) (offsetX() + b.centerX() * scale()), cy = (int) (offsetY() + b.centerY() * scale());
        int x = cx + 14, y = cy - height / 2;
        if (x + width > getWidth() - 4) x = cx - 14 - width; // keep it on screen
        Rectangle box = new Rectangle(x, y, width, height);
        if (!must) for (Rectangle t : taken) if (t.intersects(box)) return;
        taken.add(box);
        Color accent = b == from ? Theme.start() : b == to ? Theme.end() : Theme.marker();
        g2.setColor(new Color(0, 0, 0, 40));
        g2.fillRoundRect(x + 1, y + 2, width, height, 10, 10);
        g2.setColor(Theme.pillBg(must));
        g2.fillRoundRect(x, y, width, height, 10, 10);
        if (must) {
            g2.setColor(accent);
            g2.setStroke(new BasicStroke(1.6f));
            g2.drawRoundRect(x, y, width, height, 10, 10);
        }
        g2.setColor(must ? Theme.pillLabel(accent) : Theme.pillText());
        g2.drawString(b.name, x + 7, y + fm.getAscent() + 1);
    }

    private void drawHint(Graphics2D g2, String text) {
        g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
        FontMetrics fm = g2.getFontMetrics();
        int w = fm.stringWidth(text) + 24, h = 26, x = 12, y = getHeight() - h - 12;
        g2.setColor(new Color(20, 20, 24, 170));
        g2.fillRoundRect(x, y, w, h, h, h);
        g2.setColor(new Color(255, 255, 255, 230));
        g2.drawString(text, x + 12, y + 17);
    }

    private void drawZoomButtons(Graphics2D g2) {
        String[] labels = {"+", "\u2212", "\u2302"};
        int size = 34, gap = 6, x = getWidth() - size - 14, y = 14;
        for (int i = 0; i < 3; i++) {
            zoomButtons[i].setBounds(x, y + i * (size + gap), size, size);
            Rectangle r = zoomButtons[i];
            g2.setColor(new Color(0, 0, 0, 50));
            g2.fillRoundRect(r.x + 1, r.y + 2, r.width, r.height, 12, 12);
            g2.setColor(Theme.buttonBg());
            g2.fillRoundRect(r.x, r.y, r.width, r.height, 12, 12);
            g2.setColor(Theme.buttonText());
            g2.setFont(new Font("SansSerif", Font.BOLD, i == 2 ? 20 : 22));
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(labels[i], r.x + (r.width - fm.stringWidth(labels[i])) / 2,
                    r.y + (r.height + fm.getAscent() - fm.getDescent()) / 2);
        }
    }

    private void drawBanner(Graphics2D g2, String text) {
        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        int w = g2.getFontMetrics().stringWidth(text) + 24;
        g2.setColor(new Color(20, 20, 24, 200));
        g2.fillRoundRect(12, 12, w, 28, 28, 28);
        g2.setColor(Color.ORANGE);
        g2.drawString(text, 24, 31);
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
