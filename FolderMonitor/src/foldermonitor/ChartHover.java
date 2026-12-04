package foldermonitor;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.panel.AbstractOverlay;
import org.jfree.chart.panel.Overlay;
import org.jfree.chart.plot.Plot;
import org.jfree.chart.plot.XYPlot;
import org.jfree.data.xy.XYDataset;

// Подсказка при наведении на линейный график (по времени): вертикальная направляющая, маркер на ближайшем
// измерении у каждой линии и окно со временем и ТОЧНЫМИ значениями ВСЕХ линий на эту дату.
//
// Окно рисуется прямо поверх графика (а не отдельным всплывающим окном), поэтому оно появляется
// мгновенно и по построению не выходит за границы графика. Стандартные подсказки JFreeChart выключаются.
public final class ChartHover {

    private ChartHover() { }

    // datePattern: "dd.MM.yyyy HH:mm" для измерений, "dd.MM.yyyy" для рядов по дням.
    // valueFormat и unit: как показывать значение ("0,04", " ГБ"); unit с пробелом впереди.
    public static void attach(ChartPanel panel, String datePattern, NumberFormat valueFormat, String unit) {
        Plot plot = panel.getChart().getPlot();
        if (ChartStyle.isCompact() || !(plot instanceof XYPlot xy)) {
            return;                      // в миниатюре подсказок нет
        }
        panel.setDisplayToolTips(false);
        HoverOverlay overlay = new HoverOverlay(xy, new SimpleDateFormat(datePattern), valueFormat, unit);
        panel.addOverlay(overlay);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                overlay.update(panel, e.getPoint());
            }

            @Override
            public void mouseExited(MouseEvent e) {
                overlay.clear();
            }
        };
        panel.addMouseMotionListener(mouse);
        panel.addMouseListener(mouse);
    }

    private record Row(String name, Color color, double x, double y) { }

    private record Hit(double refX, double cursorY, List<Row> rows) { }

    private static final class HoverOverlay extends AbstractOverlay implements Overlay {

        private static final int PAD = 8;
        private static final int OFFSET = 14;

        private final XYPlot plot;
        private final SimpleDateFormat dateFormat;
        private final NumberFormat valueFormat;
        private final String unit;
        private Hit hit;

        HoverOverlay(XYPlot plot, SimpleDateFormat dateFormat, NumberFormat valueFormat, String unit) {
            this.plot = plot;
            this.dateFormat = dateFormat;
            this.valueFormat = valueFormat;
            this.unit = unit;
        }

        void update(ChartPanel panel, java.awt.Point screenPoint) {
            Point2D p = panel.translateScreenToJava2D(screenPoint);
            hit = find(panel, p);
            fireOverlayChanged();            // перерисовать только наложение, не весь график
        }

        void clear() {
            if (hit != null) {
                hit = null;
                fireOverlayChanged();
            }
        }

        // Ближайшее измерение к курсору и значения всех линий на эту дату
        private Hit find(ChartPanel panel, Point2D p) {
            Rectangle2D area = panel.getChartRenderingInfo().getPlotInfo().getDataArea();
            XYDataset data = plot.getDataset(0);
            if (area == null || area.isEmpty() || data == null || !area.contains(p)) {
                return null;
            }
            double xValue = plot.getDomainAxis().java2DToValue(p.getX(), area, plot.getDomainAxisEdge());

            // опорная дата: измерение любой линии, ближайшее к курсору
            double refX = Double.NaN;
            double best = Double.MAX_VALUE;
            for (int s = 0; s < data.getSeriesCount(); s++) {
                int i = nearest(data, s, xValue);
                if (i < 0) {
                    continue;
                }
                double dist = Math.abs(data.getXValue(s, i) - xValue);
                if (dist < best) {
                    best = dist;
                    refX = data.getXValue(s, i);
                }
            }
            if (Double.isNaN(refX)) {
                return null;
            }

            // у каждой линии: значение в ближайшем к опорной дате измерении, если линия на эту дату уже идёт
            List<Row> rows = new ArrayList<>();
            for (int s = 0; s < data.getSeriesCount(); s++) {
                int count = data.getItemCount(s);
                if (count == 0 || refX < data.getXValue(s, 0) - 1 || refX > data.getXValue(s, count - 1) + 1) {
                    continue;
                }
                int i = nearest(data, s, refX);
                double y = data.getYValue(s, i);
                if (Double.isNaN(y)) {
                    continue;
                }
                rows.add(new Row(String.valueOf(data.getSeriesKey(s)), colorOf(s), data.getXValue(s, i), y));
            }
            return rows.isEmpty() ? null : new Hit(refX, p.getY(), rows);
        }

        private Color colorOf(int series) {
            Paint paint = plot.getRenderer().getSeriesPaint(series);
            return paint instanceof Color c ? c : Theme.ACCENT;
        }

        // Индекс точки ряда, ближайшей к x (ряд отсортирован по времени); -1 для пустого ряда
        private static int nearest(XYDataset data, int series, double x) {
            int count = data.getItemCount(series);
            if (count == 0) {
                return -1;
            }
            int lo = 0;
            int hi = count - 1;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (data.getXValue(series, mid) < x) {
                    lo = mid + 1;
                } else {
                    hi = mid;
                }
            }
            if (lo > 0 && x - data.getXValue(series, lo - 1) < data.getXValue(series, lo) - x) {
                return lo - 1;
            }
            return lo;
        }

        @Override
        public void paintOverlay(Graphics2D g2, ChartPanel panel) {
            Hit h = hit;
            Rectangle2D area = panel.getChartRenderingInfo().getPlotInfo().getDataArea();
            if (h == null || area == null || area.isEmpty()) {
                return;
            }
            Graphics2D g = (Graphics2D) g2.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                ValueAxis xAxis = plot.getDomainAxis();
                ValueAxis yAxis = plot.getRangeAxis();
                double gx = xAxis.valueToJava2D(h.refX(), area, plot.getDomainAxisEdge());

                // направляющая и маркеры: только внутри области графика
                Graphics2D inside = (Graphics2D) g.create();
                inside.clip(area);
                inside.setComposite(AlphaComposite.SrcOver.derive(0.7f));
                inside.setColor(Theme.TEXT_DIM);
                inside.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                        10f, new float[] {4f, 4f}, 0f));
                inside.draw(new Line2D.Double(gx, area.getMinY(), gx, area.getMaxY()));
                inside.setComposite(AlphaComposite.SrcOver);
                inside.setStroke(new BasicStroke(1.5f));
                for (Row r : h.rows()) {
                    double px = xAxis.valueToJava2D(r.x(), area, plot.getDomainAxisEdge());
                    double py = yAxis.valueToJava2D(r.y(), area, plot.getRangeAxisEdge());
                    Ellipse2D dot = new Ellipse2D.Double(px - 4.5, py - 4.5, 9, 9);
                    inside.setColor(r.color());
                    inside.fill(dot);
                    inside.setColor(Theme.BG);
                    inside.draw(dot);
                }
                inside.dispose();

                drawBox(g, panel, h, gx);
            } finally {
                g.dispose();
            }
        }

        // Окно подсказки: заголовок с датой и строки "цветная метка, название, значение"
        private void drawBox(Graphics2D g, ChartPanel panel, Hit h, double guideX) {
            g.setFont(Theme.FONT_NORMAL);
            FontMetrics fm = g.getFontMetrics();
            String header = dateFormat.format(new Date((long) h.refX()));
            boolean names = h.rows().size() > 1;
            int lineHeight = fm.getHeight() + 3;
            int swatch = 9;
            int swatchGap = 7;

            List<String[]> lines = new ArrayList<>();     // {имя, значение с единицей, время (если другое)}
            int textWidth = fm.stringWidth(header);
            for (Row r : h.rows()) {
                String when = dateFormat.format(new Date((long) r.x()));
                String value = valueFormat.format(r.y()) + unit;
                String name = names ? r.name() + "  " : "";
                String extra = when.equals(header) ? "" : "  · " + when;
                lines.add(new String[] {name, value, extra});
                textWidth = Math.max(textWidth, swatch + swatchGap + fm.stringWidth(name + value + extra));
            }
            int boxW = textWidth + 2 * PAD;
            int boxH = (lines.size() + 1) * lineHeight + 2 * PAD - 3;

            // справа от направляющей; не помещается: слева. По вертикали около курсора, в пределах графика
            double x = guideX + OFFSET;
            if (x + boxW > panel.getWidth() - 4) {
                x = guideX - OFFSET - boxW;
            }
            x = Math.max(4, Math.min(x, panel.getWidth() - boxW - 4));
            double y = Math.max(4, Math.min(h.cursorY() - boxH / 2.0, panel.getHeight() - boxH - 4));

            Rectangle2D box = new Rectangle2D.Double(x, y, boxW, boxH);
            g.setColor(new Color(Theme.PANEL.getRed(), Theme.PANEL.getGreen(), Theme.PANEL.getBlue(), 245));
            g.fill(box);
            g.setColor(Theme.ACCENT);
            g.setStroke(new BasicStroke(1f));
            g.draw(box);

            float textX = (float) x + PAD;
            float baseline = (float) y + PAD + fm.getAscent() - 1;
            g.setColor(Theme.TEXT_DIM);
            g.drawString(header, textX, baseline);
            for (int i = 0; i < lines.size(); i++) {
                baseline += lineHeight;
                String[] line = lines.get(i);
                g.setColor(h.rows().get(i).color());
                g.fill(new Ellipse2D.Double(textX, baseline - fm.getAscent() / 2.0 - swatch / 2.0 + 1, swatch, swatch));
                float cursor = textX + swatch + swatchGap;
                g.setColor(Theme.TEXT);
                g.drawString(line[0], cursor, baseline);
                cursor += fm.stringWidth(line[0]);
                g.setColor(Theme.VALUE);
                g.drawString(line[1], cursor, baseline);
                cursor += fm.stringWidth(line[1]);
                g.setColor(Theme.TEXT_DIM);
                g.drawString(line[2], cursor, baseline);
            }
        }
    }
}
