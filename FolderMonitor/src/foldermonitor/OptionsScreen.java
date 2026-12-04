package foldermonitor;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.BiConsumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

// Экран 2: "ВЫБЕРИТЕ ГРАФИК". Сверху тонкая панель периода, под ней сетка карточек с миниатюрами графиков,
// нарисованными реальными данными выбранной папки (папок) за выбранный период. Клик по карточке открывает
// график. История читается ОДИН раз при открытии экрана, при смене периода миниатюры строятся заново
// из уже прочитанных данных. Если графику нечего показать, карточка затемнена и не кликается.
public class OptionsScreen extends JPanel {

    private static final int COLUMNS = 3;
    private static final int MIN_CARD_WIDTH = 230;     // меньше миниатюры становятся нечитаемыми:
    private static final int MIN_CARD_HEIGHT = 130;    // при тесном окне появляется прокрутка
    private static final int SINGLE_ROW_HEIGHT = 320;  // если карточек всего одна строка (сравнение), они крупнее
    private static final String[] GROUPS = {"Динамика", "Структура", "Прирост"};

    private final JRadioButton days7 = radio("7 дней");
    private final JRadioButton days30 = radio("30 дней");
    private final JRadioButton days90 = radio("90 дней");
    private final JRadioButton allTime = radio("Всё время");
    private final JRadioButton custom = radio("Свой период");
    private final JTextField fromField = new JTextField(9);
    private final JTextField toField = new JTextField(9);
    private final JLabel hint = new JLabel(" ");        // подсказка формата дат или текст ошибки

    private final List<Card> cards = new ArrayList<>();
    private final BiConsumer<ChartView, ChartPeriod> onShow;
    private final Timer customDelay;                     // даёт договорить ввод даты, потом обновляет миниатюры
    private final JPanel gridArea = new JPanel(new BorderLayout());
    private List<FolderHistory> histories;               // null, пока читаются файлы

    public OptionsScreen(List<Path> folders, List<ChartView> charts, ChartPeriod preselectedPeriod,
            DataProvider data, BiConsumer<ChartView, ChartPeriod> onShow, Runnable onBack) {
        super(new BorderLayout(0, 10));
        this.onShow = onShow;
        setBackground(Theme.BG);
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        // ---- заголовок и панель периода ----
        JLabel title = new JLabel("ВЫБЕРИТЕ ГРАФИК");
        title.setFont(Theme.FONT_TITLE);
        title.setForeground(Theme.ACCENT);
        JLabel what = new JLabel(folders.size() == 1 ? folders.get(0).toString()
                : "Сравнение папок: " + folders.size());
        what.setFont(Theme.FONT_SUBTITLE);
        what.setForeground(Theme.TEXT_DIM);
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(title, BorderLayout.NORTH);
        header.add(what, BorderLayout.SOUTH);

        JPanel north = new JPanel();
        north.setOpaque(false);
        north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
        header.setAlignmentX(LEFT_ALIGNMENT);
        north.add(header);
        north.add(Box.createVerticalStrut(10));
        JPanel periodPanel = buildPeriodPanel(preselectedPeriod);
        periodPanel.setAlignmentX(LEFT_ALIGNMENT);
        north.add(periodPanel);

        // ---- сетка карточек ----
        gridArea.setOpaque(false);
        if (charts.isEmpty()) {
            gridArea.add(ChartStyle.message("<html><center>Для такого выбора папок<br>"
                    + "графиков пока нет.</center></html>"), BorderLayout.CENTER);
        } else {
            JScrollPane scroll = new JScrollPane(buildGrid(charts),
                    ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                    ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.setOpaque(false);
            scroll.getViewport().setOpaque(false);
            scroll.getVerticalScrollBar().setUnitIncrement(16);
            gridArea.add(scroll, BorderLayout.CENTER);
        }

        // ---- кнопка ----
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        buttons.setOpaque(false);
        ThemedButton back = new ThemedButton("Назад");
        back.addActionListener(e -> onBack.run());
        buttons.add(back);

        add(north, BorderLayout.NORTH);
        add(gridArea, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);

        customDelay = new Timer(450, e -> refresh());
        customDelay.setRepeats(false);
        if (!charts.isEmpty()) {
            load(folders, data);
        }
    }

    // ---------- период ----------

    private JPanel buildPeriodPanel(ChartPeriod preselected) {
        ButtonGroup group = new ButtonGroup();
        for (JRadioButton b : List.of(days7, days30, days90, allTime, custom)) {
            group.add(b);
        }
        styleField(fromField);
        styleField(toField);
        LocalDate today = LocalDate.now();
        fromField.setText(today.minusDays(30).toString());
        toField.setText(today.toString());
        applyPeriod(preselected);

        // смена кнопки меняет период сразу; в полях дат ждём паузу в наборе
        for (JRadioButton b : List.of(days7, days30, days90, allTime, custom)) {
            b.addActionListener(e -> {
                updateCustomEnabled();
                refresh();
            });
        }
        DocumentListener typing = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                customDelay.restart();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                customDelay.restart();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                customDelay.restart();
            }
        };
        fromField.getDocument().addDocumentListener(typing);
        toField.getDocument().addDocumentListener(typing);
        hint.setFont(Theme.FONT_SMALL);
        updateCustomEnabled();

        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        row.setOpaque(false);
        row.setBorder(HudBorder.of("Период", 4));
        for (JRadioButton b : List.of(days7, days30, days90, allTime, custom)) {
            row.add(b);
        }
        row.add(label("с"));
        row.add(fromField);
        row.add(label("по"));
        row.add(toField);
        row.add(hint);
        return row;
    }

    // Выбранный период или null, если свой период введён неверно (тогда в hint написана причина)
    private ChartPeriod readPeriod() {
        showHint();
        if (days7.isSelected()) {
            return ChartPeriod.last(ChartPeriod.Kind.DAYS_7);
        }
        if (days30.isSelected()) {
            return ChartPeriod.last(ChartPeriod.Kind.DAYS_30);
        }
        if (days90.isSelected()) {
            return ChartPeriod.last(ChartPeriod.Kind.DAYS_90);
        }
        if (allTime.isSelected()) {
            return ChartPeriod.all();
        }
        try {
            LocalDate from = LocalDate.parse(fromField.getText().trim());
            LocalDate to = LocalDate.parse(toField.getText().trim());
            if (from.isAfter(to)) {
                showError("Начало периода позже конца");
                return null;
            }
            return ChartPeriod.custom(from, to);
        } catch (DateTimeParseException e) {
            showError("Дата: ГГГГ-ММ-ДД");
            return null;
        }
    }

    private void showHint() {
        hint.setForeground(Theme.TEXT_DIM);
        hint.setText(custom.isSelected() ? "формат ГГГГ-ММ-ДД" : " ");
    }

    private void showError(String text) {
        hint.setForeground(Theme.WARN);
        hint.setText(text);
    }

    private void applyPeriod(ChartPeriod period) {
        switch (period.kind()) {
            case DAYS_7 -> days7.setSelected(true);
            case DAYS_30 -> days30.setSelected(true);
            case DAYS_90 -> days90.setSelected(true);
            case CUSTOM -> {
                custom.setSelected(true);
                fromField.setText(period.from().toString());
                toField.setText(period.to().toString());
            }
            default -> allTime.setSelected(true);
        }
    }

    private void updateCustomEnabled() {
        fromField.setEnabled(custom.isSelected());
        toField.setEnabled(custom.isSelected());
    }

    // ---------- данные и миниатюры ----------

    // Чтение CSV в фоне, один раз на все карточки
    private void load(List<Path> folders, DataProvider data) {
        new SwingWorker<List<FolderHistory>, Void>() {
            @Override
            protected List<FolderHistory> doInBackground() throws Exception {
                List<FolderHistory> result = new ArrayList<>();
                for (Path folder : folders) {
                    result.add(data.load(folder));
                }
                return result;
            }

            @Override
            protected void done() {
                try {
                    histories = get();
                    refresh();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    AppLog.error("Не удалось прочитать историю для миниатюр", e.getCause());
                    gridArea.removeAll();
                    JLabel text = ChartStyle.message("Не удалось прочитать данные: " + e.getCause().getMessage());
                    text.setForeground(Theme.WARN);
                    gridArea.add(text, BorderLayout.CENTER);
                    gridArea.revalidate();
                    gridArea.repaint();
                }
            }
        }.execute();
    }

    // Перестроить все миниатюры для текущего периода (из уже прочитанных данных)
    private void refresh() {
        ChartPeriod period = readPeriod();
        if (period == null || histories == null) {
            return;
        }
        for (Card card : cards) {
            JComponent thumbnail = null;
            try {
                thumbnail = card.chart.createCompact(histories, period);
            } catch (RuntimeException e) {
                AppLog.error("Не удалось построить миниатюру: " + card.chart.title(), e);
            }
            card.setThumbnail(thumbnail);
        }
    }

    private void open(ChartView chart) {
        ChartPeriod period = readPeriod();
        if (period != null) {
            onShow.accept(chart, period);
        }
    }

    // ---------- сетка ----------

    // Ряды по три карточки; для одной папки у каждого ряда заголовок группы (Динамика / Структура / Прирост)
    private JComponent buildGrid(List<ChartView> charts) {
        boolean groups = !charts.get(0).forSeveralFolders();
        int rows = (charts.size() + COLUMNS - 1) / COLUMNS;
        int cardHeight = rows == 1 ? SINGLE_ROW_HEIGHT : MIN_CARD_HEIGHT;
        CardGrid grid = new CardGrid(rows, rows > 1);       // одна строка не растягивается на всю высоту окна
        for (int r = 0; r < rows; r++) {
            JPanel cells = new JPanel(new GridLayout(1, COLUMNS, 8, 0));
            cells.setOpaque(false);
            for (int c = 0; c < COLUMNS; c++) {
                int index = r * COLUMNS + c;
                if (index < charts.size()) {
                    Card card = new Card(charts.get(index), cardHeight);
                    cards.add(card);
                    cells.add(card);
                } else {
                    JPanel empty = new JPanel();
                    empty.setOpaque(false);
                    empty.setPreferredSize(new Dimension(MIN_CARD_WIDTH, cardHeight));
                    cells.add(empty);
                }
            }
            JPanel row = new JPanel(new BorderLayout(0, 3));
            row.setOpaque(false);
            if (groups && r < GROUPS.length) {
                JLabel group = new JLabel(GROUPS[r].toUpperCase());
                group.setFont(Theme.FONT_BOLD);
                group.setForeground(Theme.ACCENT_DIM);
                row.add(group, BorderLayout.NORTH);
            }
            row.add(cells, BorderLayout.CENTER);
            grid.add(row);
        }
        return grid;
    }

    // Сетка, которая растягивается на всё место, но не сжимается меньше минимального размера карточек:
    // в тесном окне появляется прокрутка вместо нечитаемых миниатюр.
    private static final class CardGrid extends JPanel implements Scrollable {

        private final boolean stretchHeight;

        CardGrid(int rows, boolean stretchHeight) {
            super(new GridLayout(rows, 1, 0, 10));
            this.stretchHeight = stretchHeight;
            setOpaque(false);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return orientation == SwingConstants.VERTICAL ? visible.height : visible.width;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            Container parent = getParent();
            return parent instanceof JViewport v && v.getWidth() >= getPreferredSize().width;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            Container parent = getParent();
            return stretchHeight && parent instanceof JViewport v && v.getHeight() >= getPreferredSize().height;
        }
    }

    // Карточка графика: рамка с названием в углу, миниатюра, под ней строка описания.
    // Под курсором рамка подсвечивается, клик открывает график. Нет данных: затемнена и не кликается.
    private final class Card extends JPanel {

        private final ChartView chart;
        private final JPanel body = new JPanel(new BorderLayout());
        private final JLabel description;
        private boolean clickable;       // есть что показать
        private boolean loading = true;  // данные ещё читаются
        private boolean hover;

        Card(ChartView chart, int height) {
            super(new BorderLayout(0, 4));
            this.chart = chart;
            setOpaque(false);
            setPreferredSize(new Dimension(MIN_CARD_WIDTH, height));
            body.setOpaque(false);
            description = new JLabel(chart.description());
            description.setFont(Theme.FONT_SMALL);
            add(body, BorderLayout.CENTER);
            add(description, BorderLayout.SOUTH);
            showMessage("ЗАГРУЗКА…");
            applyStyle();

            // мышь слушает сама карточка: миниатюра внутри мышь не принимает
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    applyStyle();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    applyStyle();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (clickable && e.getButton() == MouseEvent.BUTTON1 && contains(e.getPoint())) {
                        open(Card.this.chart);
                    }
                }
            };
            addMouseListener(mouse);
        }

        // thumbnail == null: графику нечего показать
        void setThumbnail(JComponent thumbnail) {
            loading = false;
            if (thumbnail == null) {
                clickable = false;
                showMessage("НЕТ ДАННЫХ");
            } else {
                clickable = true;
                body.removeAll();
                body.add(thumbnail, BorderLayout.CENTER);
            }
            applyStyle();
            body.revalidate();
            body.repaint();
        }

        private void showMessage(String text) {
            body.removeAll();
            JLabel label = ChartStyle.message(text);
            label.setFont(Theme.FONT_SMALL);
            body.add(label, BorderLayout.CENTER);
        }

        private void applyStyle() {
            boolean noData = !clickable && !loading;
            Color line = noData ? Theme.GRID : (clickable && hover ? Theme.ACCENT : Theme.BORDER);
            Color titleColor = noData ? Theme.TEXT_DIM : Theme.ACCENT;
            setBorder(HudBorder.of(chart.title(), 4, line, titleColor));
            description.setForeground(clickable && hover ? Theme.TEXT : Theme.TEXT_DIM);
            setCursor(clickable ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
            setToolTipText(chart.description());
            repaint();
        }
    }

    // ---------- мелочи ----------

    private static JRadioButton radio(String text) {
        JRadioButton button = new JRadioButton(text);
        button.setOpaque(false);
        button.setForeground(Theme.TEXT);
        button.setFont(Theme.FONT_NORMAL);
        button.setFocusPainted(false);
        return button;
    }

    private static JLabel label(String text) {
        JLabel label = new JLabel(text);
        label.setFont(Theme.FONT_NORMAL);
        label.setForeground(Theme.TEXT);
        return label;
    }

    private static void styleField(JTextField field) {
        field.setFont(Theme.FONT_NORMAL);
        field.setForeground(Theme.TEXT);
        field.setCaretColor(Theme.ACCENT);
    }
}
