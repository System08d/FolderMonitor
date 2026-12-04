package foldermonitor;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.ToolTipManager;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.panel.AbstractOverlay;
import org.jfree.chart.panel.Overlay;
import org.jfree.chart.plot.RingPlot;
import org.jfree.data.general.DefaultPieDataset;

// Основа для кольцевых диаграмм «из чего состоит папка» на ПОСЛЕДНЮЮ дату измерения в периоде.
// Всё общее (выбор даты, «топ 8 + Прочее», цвета, легенда, число в центре, подсказки)
// написано здесь. Конкретная диаграмма только говорит, какие у неё доли.
//
// Раскладка одинакова у всех колец: кольцо занимает всё место слева от легенды, легенда справа
// в колонке ФИКСИРОВАННОЙ ширины. Поэтому диаметр и центр кольца не зависят от того, какие у долей
// имена, а зависят только от размера окна.
public abstract class DonutChartBase implements ChartView {

    private static final int MAX_NAMED_SLICES = 8;       // больше именованных долей кольцо не читается
    private static final String OTHER = "Прочее";
    private static final int LEGEND_WIDTH = 380;         // ширина колонки легенды, px
    private static final Locale RU = Locale.forLanguageTag("ru");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Font LEGEND_FONT = Theme.FONT_NORMAL.deriveFont(15f);   // на 2 pt крупнее прежнего
    private static final Font CENTER_UNIT_FONT = Theme.FONT_NORMAL.deriveFont(14f);

    // ---- то, чем отличаются диаграммы ----

    // Вернуть доли по последнему измерению: имя доли → значение (в единицах unitText()).
    // Если построить нельзя, бросить NoSlices с текстом для пользователя.
    protected abstract Map<String, Double> slices(Measurement root, List<Measurement> subfolders)
            throws NoSlices;

    // Единица в легенде и подсказке, с пробелом впереди: " ГБ", " файлов"
    protected abstract String unitText();

    // true: значения целые (файлы), false: размер в ГБ по общему правилу (Fmt)
    protected abstract boolean wholeNumbers();

    // Число в центре кольца (первая строка): сумма всех долей, готовая к показу, без единицы
    protected abstract String centerNumber(double total);

    // Единица под числом (вторая строка, мелкая серая): "ГБ", "файлов"
    protected abstract String centerUnit();

    // Порядок, по которому доли получают цвета: первый в списке берёт первый цвет палитры и т. д.
    // По умолчанию: подпапки по размеру, от большей к меньшей. Так одна и та же подпапка
    // получает один и тот же цвет на диаграммах 3.2 и 3.3.
    protected List<String> colorOrder(Measurement root, List<Measurement> subfolders) {
        List<Measurement> bySize = new ArrayList<>(subfolders);
        bySize.sort(Comparator.comparingLong(Measurement::sizeBytes).reversed()
                .thenComparing(Measurement::name));
        List<String> names = new ArrayList<>();
        for (Measurement m : bySize) {
            names.add(m.name());
        }
        return names;
    }

    // Нечего показывать: сообщение вместо диаграммы
    protected static final class NoSlices extends Exception {
        public NoSlices(String message) {
            super(message);
        }
    }

    // ---- помощники для наследников ----

    // Топ-8 подпапок по значению, остальное и всё, что не вошло в подпапки, уходит в «Прочее».
    // rootValue: значение самой папки; «Прочее» = rootValue − сумма показанных подпапок.
    protected static Map<String, Double> topWithOther(List<Measurement> subfolders,
            java.util.function.ToDoubleFunction<Measurement> value, double rootValue) {
        List<Measurement> sorted = new ArrayList<>(subfolders);
        sorted.sort(Comparator.comparingDouble(value).reversed());

        Map<String, Double> result = new LinkedHashMap<>();
        double shown = 0;
        for (Measurement m : sorted) {
            double v = value.applyAsDouble(m);
            if (v <= 0 || result.size() >= MAX_NAMED_SLICES) {
                continue;
            }
            result.put(m.name(), v);
            shown += v;
        }
        double other = rootValue - shown;
        if (other > 0) {
            String key = OTHER;
            while (result.containsKey(key)) {
                key = key + "*";     // подпапка с таким же именем, как у «Прочее»: не склеиваем
            }
            result.put(key, other);
        }
        return result;
    }

    // ---- общая часть ----

    @Override
    public boolean forSeveralFolders() {
        return false;
    }

    @Override
    public final JComponent create(List<FolderHistory> histories, ChartPeriod period) {
        FolderHistory history = histories.get(0);
        List<Measurement> rows = history.root(period);
        if (rows.isEmpty()) {
            return ChartStyle.message("За выбранный период нет измерений");
        }
        Measurement last = rows.get(rows.size() - 1);

        // подпапки того же прохода: у них то же время, что у строки самой папки
        List<Measurement> subfolders = new ArrayList<>();
        for (Measurement m : history.rows()) {
            if (!m.isFolderItself() && m.time().equals(last.time())) {
                subfolders.add(m);
            }
        }

        Map<String, Double> slices;
        try {
            slices = slices(last, subfolders);
        } catch (NoSlices e) {
            return ChartStyle.message(e.getMessage());
        }
        double total = 0;
        for (double v : slices.values()) {
            total += v;
        }
        if (slices.isEmpty() || total <= 0) {
            return ChartStyle.message("В последнем измерении нет данных для этой диаграммы");
        }

        Map<String, Color> colors = assignColors(slices, colorOrder(last, subfolders));

        // Ключи набора данных: полные имена (в подсказке над сектором видно имя целиком;
        // в легенде длинные имена сокращаем сами по ширине колонки)
        DefaultPieDataset<String> dataset = new DefaultPieDataset<>();
        for (Map.Entry<String, Double> e : slices.entrySet()) {
            dataset.setValue(e.getKey(), e.getValue());
        }

        RingPlot plot = new RingPlot(dataset);
        styleRing(plot);
        for (String name : slices.keySet()) {
            plot.setSectionPaint(name, colors.get(name));
        }

        NumberFormat numbers = wholeNumbers()
                ? new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(RU))
                : Fmt.gbFormat(false);
        NumberFormat percents = new DecimalFormat("0.0%", DecimalFormatSymbols.getInstance(RU));

        // заголовка и легенды JFreeChart нет: легенда своя, в колонке фиксированной ширины
        JFreeChart chart = new JFreeChart(null, JFreeChart.DEFAULT_TITLE_FONT, plot, false);
        ChartStyle.apply(chart);
        ChartPanel panel = ChartStyle.panel(chart);
        if (ChartStyle.isCompact()) {
            return panel;            // миниатюра: только кольцо, без числа в центре, легенды и подсказок
        }
        panel.addOverlay(new CenterTextOverlay(centerNumber(total), centerUnit()));

        // подсказка при наведении на сектор: полное имя, значение и доля (как в легенде); сектор подсвечивается
        Map<String, ChartHoverItems.Tip> tips = new HashMap<>();
        for (Map.Entry<String, Double> e : slices.entrySet()) {
            String valueText = numbers.format(e.getValue()) + unitText()
                    + " (" + percents.format(e.getValue() / total) + ")";
            tips.put(e.getKey(), new ChartHoverItems.Tip(e.getKey(), valueText, "", colors.get(e.getKey())));
        }
        ChartHoverItems.attachRing(panel, tips);

        List<LegendRow> legendRows = new ArrayList<>();
        for (Map.Entry<String, Double> e : slices.entrySet()) {
            legendRows.add(new LegendRow(e.getKey(), numbers.format(e.getValue()) + unitText()
                    + " (" + percents.format(e.getValue() / total) + ")", colors.get(e.getKey())));
        }
        JPanel legendHolder = new JPanel(new GridBagLayout());      // центрирует легенду по вертикали
        legendHolder.setBackground(Theme.BG);
        legendHolder.setPreferredSize(new Dimension(LEGEND_WIDTH, 10));
        legendHolder.add(new LegendComponent(legendRows));

        JPanel body = new JPanel(new BorderLayout());
        body.setBackground(Theme.BG);
        body.add(panel, BorderLayout.CENTER);
        body.add(legendHolder, BorderLayout.EAST);
        return ChartStyle.withCaption("Данные на " + DATE_TIME.format(last.time()), body);
    }

    // Цвета долей. «Прочее» всегда серо-зелёное. Остальные берут цвет по месту в colorOrder (если оно в
    // пределах палитры и цвет свободен), оставшиеся получают свободные цвета по порядку.
    private static Map<String, Color> assignColors(Map<String, Double> slices, List<String> order) {
        int paletteSize = ChartStyle.sliceColorCount();
        boolean[] used = new boolean[paletteSize];
        Map<String, Color> colors = new HashMap<>();
        for (String name : slices.keySet()) {
            if (isOther(name)) {
                colors.put(name, ChartStyle.otherSliceColor());
                continue;
            }
            int index = order.indexOf(name);
            if (index >= 0 && index < paletteSize && !used[index]) {
                used[index] = true;
                colors.put(name, ChartStyle.sliceColor(index));
            }
        }
        int next = 0;
        for (String name : slices.keySet()) {
            if (colors.containsKey(name)) {
                continue;
            }
            while (next < paletteSize && used[next]) {
                next++;
            }
            colors.put(name, ChartStyle.sliceColor(next));      // палитра кончилась: цвета повторятся
            if (next < paletteSize) {
                used[next] = true;
            }
        }
        return colors;
    }

    private static boolean isOther(String name) {
        return name.startsWith(OTHER);
    }

    // Настройки кольца, общие для всех диаграмм
    private static void styleRing(RingPlot plot) {
        plot.setBackgroundPaint(Theme.BG);
        plot.setOutlineVisible(false);
        plot.setShadowPaint(null);
        plot.setLabelGenerator(null);               // подписей на кольце нет, всё в легенде
        plot.setSectionOutlinesVisible(false);
        plot.setSeparatorsVisible(true);
        plot.setSeparatorPaint(Theme.BG);           // тёмные щели между долями
        plot.setSeparatorStroke(new BasicStroke(2f));
        plot.setSectionDepth(0.38);                 // толщина кольца
        plot.setInteriorGap(0.06);
        plot.setStartAngle(90);
    }

    // ---------- число и единица в центре кольца ----------

    // Рисуется поверх графика по центру кольца: сверху число (жёлто-зелёное), под ним единица (серая).
    // Шрифты и цвета одинаковы у всех колец; положение берётся из области самого кольца.
    private static final class CenterTextOverlay extends AbstractOverlay implements Overlay {

        private final String number;
        private final String unit;

        CenterTextOverlay(String number, String unit) {
            this.number = number;
            this.unit = unit;
        }

        @Override
        public void paintOverlay(Graphics2D g2, ChartPanel chartPanel) {
            Rectangle2D area = chartPanel.getChartRenderingInfo().getPlotInfo().getDataArea();
            if (area == null || area.isEmpty()) {
                return;                              // до первой отрисовки области ещё нет
            }
            Graphics2D g = (Graphics2D) g2.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                        RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                FontMetrics big = g.getFontMetrics(Theme.FONT_BIG);
                FontMetrics small = g.getFontMetrics(CENTER_UNIT_FONT);
                int gap = 2;
                int blockHeight = big.getAscent() + gap + small.getHeight();
                double top = area.getCenterY() - blockHeight / 2.0;

                g.setFont(Theme.FONT_BIG);
                g.setColor(Theme.VALUE);
                g.drawString(number, (float) (area.getCenterX() - big.stringWidth(number) / 2.0),
                        (float) (top + big.getAscent()));

                g.setFont(CENTER_UNIT_FONT);
                g.setColor(Theme.TEXT_DIM);
                g.drawString(unit, (float) (area.getCenterX() - small.stringWidth(unit) / 2.0),
                        (float) (top + big.getAscent() + gap + small.getAscent()));
            } finally {
                g.dispose();
            }
        }
    }

    // ---------- легенда справа ----------

    private record LegendRow(String name, String valueText, Color color) { }

    // Легенда: по строке на долю, цветной кружок, имя и «значение (доля)». Колонка ФИКСИРОВАННОЙ ширины.
    // Длинное имя сокращается серединой с "…" так, чтобы вся строка влезла; полное имя в подсказке.
    private static final class LegendComponent extends JComponent {

        private static final int SWATCH = 12;
        private static final int TEXT_X = 22;
        private static final int ROW_PADDING = 8;

        private final List<LegendRow> rows;

        LegendComponent(List<LegendRow> rows) {
            this.rows = rows;
            setFont(LEGEND_FONT);
            setOpaque(false);
            ToolTipManager.sharedInstance().registerComponent(this);
        }

        private int rowHeight() {
            return getFontMetrics(LEGEND_FONT).getHeight() + ROW_PADDING;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(LEGEND_WIDTH, rows.size() * rowHeight());
        }

        @Override
        public String getToolTipText(MouseEvent event) {
            int index = event.getY() / rowHeight();
            if (index < 0 || index >= rows.size()) {
                return null;
            }
            LegendRow row = rows.get(index);
            return row.name() + ": " + row.valueText();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(LEGEND_FONT);
                FontMetrics fm = g2.getFontMetrics();
                int rowHeight = rowHeight();
                for (int i = 0; i < rows.size(); i++) {
                    LegendRow row = rows.get(i);
                    int baseline = i * rowHeight + (rowHeight - fm.getHeight()) / 2 + fm.getAscent();
                    g2.setColor(row.color());
                    g2.fill(new Ellipse2D.Double(0, baseline - fm.getAscent() / 2.0 - SWATCH / 2.0 + 1,
                            SWATCH, SWATCH));
                    g2.setColor(Theme.TEXT);
                    String suffix = ": " + row.valueText();
                    int nameWidth = getWidth() - TEXT_X - fm.stringWidth(suffix);
                    g2.drawString(elide(row.name(), nameWidth, fm) + suffix, TEXT_X, baseline);
                }
            } finally {
                g2.dispose();
            }
        }

        // Имя, сокращённое серединой, если не помещается в width пикселей
        private static String elide(String name, int width, FontMetrics fm) {
            if (fm.stringWidth(name) <= width) {
                return name;
            }
            String text = name;
            while (text.length() > 4 && fm.stringWidth(text + "…") > width) {
                text = text.substring(0, text.length() - 1);
            }
            return text + "…";
        }
    }
}
