package foldermonitor;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.Map;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.axis.CategoryAxis;
import org.jfree.chart.entity.ChartEntity;
import org.jfree.chart.entity.PieSectionEntity;
import org.jfree.chart.panel.AbstractOverlay;
import org.jfree.chart.panel.Overlay;
import org.jfree.chart.plot.CategoryPlot;
import org.jfree.chart.plot.RingPlot;
import org.jfree.chart.ui.RectangleEdge;

// Подсказки при наведении для СТОЛБЦОВ (4.1, 5.1) и КОЛЕЦ (3.1–3.3). Для линий есть ChartHover.
// Тот же вид: тёмное окно с мятной рамкой, рисуется прямо поверх графика, поэтому появляется
// сразу и не выходит за границы графика. Под курсором элемент слегка подсвечивается.
// Стандартные подсказки JFreeChart на этих графиках отключаются.
public final class ChartHoverItems {

    private ChartHoverItems() { }

    // Что показать для одного элемента: имя, значение (уже готовым текстом по правилам Fmt),
    // необязательная серая строка под значением (пустая строка = нет) и цвет метки.
    public record Tip(String name, String value, String extra, Color color) { }

    // Элемент под курсором: что написать и какую область подсветить
    private record Pick(Tip tip, Shape shape) { }

    private interface Finder {
        Pick find(ChartPanel panel, Point screen);
    }

    // ---------- публичные методы ----------

    // Столбцы: tips[i] относится к i-й категории (i-му столбцу в порядке набора данных).
    // Наведение работает на всю "полосу" категории, а не только на сам столбец,
    // поэтому на самый короткий (почти нулевой) столбец тоже можно навести.
    public static void attachBars(ChartPanel panel, List<Tip> tips) {
        if (ChartStyle.isCompact() || !(panel.getChart().getPlot() instanceof CategoryPlot plot)) {
            return;                      // в миниатюре подсказок нет
        }
        install(panel, (p, screen) -> findBar(p, plot, tips, screen));
    }

    // Кольцо: tipsByName: имя доли (тот же ключ, что в наборе данных) → подсказка
    public static void attachRing(ChartPanel panel, Map<String, Tip> tipsByName) {
        if (ChartStyle.isCompact() || !(panel.getChart().getPlot() instanceof RingPlot)) {
            return;
        }
        install(panel, (p, screen) -> findSector(p, tipsByName, screen));
    }

    // ---------- поиск элемента под курсором ----------

    private static Pick findBar(ChartPanel panel, CategoryPlot plot, List<Tip> tips, Point screen) {
        Point2D p = panel.translateScreenToJava2D(screen);
        Rectangle2D area = panel.getChartRenderingInfo().getPlotInfo().getDataArea();
        if (area == null || area.isEmpty() || plot.getDataset() == null || !area.contains(p)) {
            return null;
        }
        CategoryAxis axis = plot.getDomainAxis();
        RectangleEdge edge = plot.getDomainAxisEdge();
        boolean vertical = edge == RectangleEdge.BOTTOM || edge == RectangleEdge.TOP;   // категории по X
        double position = vertical ? p.getX() : p.getY();
        int count = plot.getDataset().getColumnCount();
        for (int i = 0; i < count && i < tips.size(); i++) {
            double start = axis.getCategoryStart(i, count, area, edge);
            double end = axis.getCategoryEnd(i, count, area, edge);
            if (position >= start && position <= end) {
                Shape band = vertical
                        ? new Rectangle2D.Double(start, area.getMinY(), end - start, area.getHeight())
                        : new Rectangle2D.Double(area.getMinX(), start, area.getWidth(), end - start);
                return new Pick(tips.get(i), band);
            }
        }
        return null;
    }

    @SuppressWarnings("rawtypes")
    private static Pick findSector(ChartPanel panel, Map<String, Tip> tipsByName, Point screen) {
        ChartEntity entity = panel.getEntityForPoint(screen.x, screen.y);
        if (!(entity instanceof PieSectionEntity section)) {
            return null;
        }
        Object key = section.getSectionKey();
        Tip tip = key == null ? null : tipsByName.get(String.valueOf(key));
        return tip == null ? null : new Pick(tip, entity.getArea());
    }

    // ---------- наложение ----------

    private static void install(ChartPanel panel, Finder finder) {
        panel.setDisplayToolTips(false);
        PickOverlay overlay = new PickOverlay();
        panel.addOverlay(overlay);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                overlay.show(finder.find(panel, e.getPoint()), e.getPoint());
            }

            @Override
            public void mouseExited(MouseEvent e) {
                overlay.show(null, null);
            }
        };
        panel.addMouseMotionListener(mouse);
        panel.addMouseListener(mouse);
    }

    private static final class PickOverlay extends AbstractOverlay implements Overlay {

        private static final int PAD = 8;
        private static final int OFFSET = 16;

        private Pick pick;
        private Point cursor;

        void show(Pick newPick, Point newCursor) {
            if (newPick == null && pick == null) {
                return;                      // и было пусто, и осталось: перерисовывать нечего
            }
            pick = newPick;
            cursor = newCursor;
            fireOverlayChanged();            // перерисовать только наложение, не весь график
        }

        @Override
        public void paintOverlay(Graphics2D g2, ChartPanel panel) {
            Pick current = pick;
            Point at = cursor;
            Rectangle2D area = panel.getChartRenderingInfo().getPlotInfo().getDataArea();
            if (current == null || at == null || area == null || area.isEmpty()) {
                return;
            }
            Graphics2D g = (Graphics2D) g2.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                highlight(g, current.shape());
                drawBox(g, panel, current.tip(), at);
            } finally {
                g.dispose();
            }
        }

        // Лёгкая подсветка: полупрозрачная светлая заливка и тонкий светлый контур
        private void highlight(Graphics2D g, Shape shape) {
            if (shape == null) {
                return;
            }
            g.setComposite(AlphaComposite.SrcOver.derive(0.16f));
            g.setColor(Color.WHITE);
            g.fill(shape);
            g.setComposite(AlphaComposite.SrcOver.derive(0.55f));
            g.setColor(Theme.TEXT);
            g.setStroke(new BasicStroke(1f));
            g.draw(shape);
            g.setComposite(AlphaComposite.SrcOver);
        }

        // Окно: строка 1 = цветная метка и имя; строка 2 = значение; строка 3 (если есть) = серая пометка
        private void drawBox(Graphics2D g, ChartPanel panel, Tip tip, Point at) {
            g.setFont(Theme.FONT_NORMAL);
            FontMetrics fm = g.getFontMetrics();
            int lineHeight = fm.getHeight() + 3;
            int swatch = 9;
            int indent = swatch + 7;
            boolean hasExtra = tip.extra() != null && !tip.extra().isEmpty();

            int maxText = Math.max(60, panel.getWidth() - 8 - 2 * PAD - indent);
            String name = elide(tip.name(), maxText, fm);
            int textWidth = fm.stringWidth(name);
            textWidth = Math.max(textWidth, fm.stringWidth(tip.value()));
            if (hasExtra) {
                textWidth = Math.max(textWidth, fm.stringWidth(elide(tip.extra(), maxText, fm)));
            }
            int lines = hasExtra ? 3 : 2;
            int boxW = textWidth + indent + 2 * PAD;
            int boxH = lines * lineHeight + 2 * PAD - 3;

            // справа и ниже курсора; не помещается: слева и/или выше; всё в пределах графика
            double x = at.x + OFFSET;
            if (x + boxW > panel.getWidth() - 4) {
                x = at.x - OFFSET - boxW;
            }
            double y = at.y + OFFSET;
            if (y + boxH > panel.getHeight() - 4) {
                y = at.y - OFFSET - boxH;
            }
            x = Math.max(4, Math.min(x, panel.getWidth() - boxW - 4));
            y = Math.max(4, Math.min(y, panel.getHeight() - boxH - 4));

            Rectangle2D box = new Rectangle2D.Double(x, y, boxW, boxH);
            g.setColor(new Color(Theme.PANEL.getRed(), Theme.PANEL.getGreen(), Theme.PANEL.getBlue(), 245));
            g.fill(box);
            g.setColor(Theme.ACCENT);
            g.setStroke(new BasicStroke(1f));
            g.draw(box);

            float textX = (float) x + PAD;
            float baseline = (float) y + PAD + fm.getAscent() - 1;
            g.setColor(tip.color());
            g.fill(new Ellipse2D.Double(textX, baseline - fm.getAscent() / 2.0 - swatch / 2.0 + 1, swatch, swatch));
            g.setColor(Theme.TEXT);
            g.drawString(name, textX + indent, baseline);

            baseline += lineHeight;
            g.setColor(Theme.VALUE);
            g.drawString(tip.value(), textX + indent, baseline);

            if (hasExtra) {
                baseline += lineHeight;
                g.setColor(Theme.TEXT_DIM);
                g.drawString(elide(tip.extra(), maxText, fm), textX + indent, baseline);
            }
        }

        // Текст, сокращённый серединой с "…", если не помещается в width пикселей
        private static String elide(String text, int width, FontMetrics fm) {
            if (fm.stringWidth(text) <= width) {
                return text;
            }
            int keep = text.length();
            while (keep > 8) {
                keep--;
                int head = keep * 2 / 3;
                String cut = text.substring(0, head) + "…" + text.substring(text.length() - (keep - head));
                if (fm.stringWidth(cut) <= width) {
                    return cut;
                }
            }
            return text.substring(0, 5) + "…";
        }
    }
}
