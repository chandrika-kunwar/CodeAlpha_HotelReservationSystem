import java.awt.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

public class HotelReservationSystem {

    // ---------- Model ----------
    enum Category {
        STANDARD(1500), DELUXE(2800), SUITE(5000);
        final int rate;
        Category(int rate) { this.rate = rate; }
    }

    static class Room {
        final int number;
        final Category category;
        Room(int number, Category category) { this.number = number; this.category = category; }
    }

    static class Booking {
        String id, guest, phone, payMethod, status;
        int room, amount, refund;
        String email = "-", guests = "1", idProof = "-", services = "None", note = "-";
        LocalDate in, out;

        String toCsv() {
            return String.join(",", id, guest, phone, String.valueOf(room), in.toString(), out.toString(),
                    String.valueOf(amount), payMethod, status, String.valueOf(refund),
                    email, guests, idProof, services, note);
        }

        static Booking fromCsv(String line) {
            String[] p = line.split(",", -1);
            Booking b = new Booking();
            b.id = p[0]; b.guest = p[1]; b.phone = p[2];
            b.room = Integer.parseInt(p[3]);
            b.in = LocalDate.parse(p[4]); b.out = LocalDate.parse(p[5]);
            b.amount = Integer.parseInt(p[6]);
            b.payMethod = p[7]; b.status = p[8];
            b.refund = Integer.parseInt(p[9]);
            if (p.length >= 15) {
                b.email = p[10]; b.guests = p[11]; b.idProof = p[12]; b.services = p[13]; b.note = p[14];
            }
            return b;
        }
    }

    // ---------- Service (business logic + File I/O) ----------
    static class Hotel {
        private final Path roomFile = Paths.get("rooms.csv");
        private final Path bookingFile = Paths.get("bookings.csv");
        final List<Room> rooms = new ArrayList<>();
        final List<Booking> bookings = new ArrayList<>();

        Hotel() throws IOException {
            if (!Files.exists(roomFile)) {
                List<String> lines = new ArrayList<>();
                for (int i = 1; i <= 5; i++) lines.add((100 + i) + ",STANDARD");
                for (int i = 1; i <= 4; i++) lines.add((200 + i) + ",DELUXE");
                for (int i = 1; i <= 3; i++) lines.add((300 + i) + ",SUITE");
                Files.write(roomFile, lines, StandardCharsets.UTF_8);
            }
            for (String line : Files.readAllLines(roomFile, StandardCharsets.UTF_8)) {
                if (line.trim().isEmpty()) continue;
                String[] p = line.split(",");
                rooms.add(new Room(Integer.parseInt(p[0].trim()), Category.valueOf(p[1].trim())));
            }
            if (Files.exists(bookingFile)) {
                for (String line : Files.readAllLines(bookingFile, StandardCharsets.UTF_8)) {
                    if (!line.trim().isEmpty()) bookings.add(Booking.fromCsv(line));
                }
            }
        }

        boolean isFree(int room, LocalDate in, LocalDate out) {
            for (Booking b : bookings) {
                if (b.room == room && (b.status.equals("CONFIRMED") || b.status.equals("CHECKED_IN"))
                        && in.isBefore(b.out) && out.isAfter(b.in)) return false;
            }
            return true;
        }

        List<Room> search(Category category, LocalDate in, LocalDate out) {
            List<Room> result = new ArrayList<>();
            for (Room r : rooms) {
                if ((category == null || r.category == category) && isFree(r.number, in, out)) result.add(r);
            }
            return result;
        }

        Booking book(Room r, Booking b) throws IOException {
            if (!isFree(r.number, b.in, b.out)) throw new IllegalStateException("Room is booked for these dates.");
            int next = 1001;
            for (Booking x : bookings) next = Math.max(next, Integer.parseInt(x.id.substring(2)) + 1);
            b.id = "BK" + next;
            b.room = r.number;
            b.status = "CONFIRMED";
            bookings.add(b);
            try {
                save();
            } catch (IOException e) {
                bookings.remove(b);
                throw e;
            }
            return b;
        }

        int total(Room r, LocalDate in, LocalDate out) {
            return (int) ChronoUnit.DAYS.between(in, out) * r.category.rate;
        }

        // Full refund if cancelled more than 1 day before check-in, else 50%
        void cancel(Booking b) throws IOException {
            if (!b.status.equals("CONFIRMED")) throw new IllegalStateException("Already cancelled.");
            if (!b.out.isAfter(LocalDate.now())) throw new IllegalStateException("Stay is already over.");
            if (!b.payMethod.equals("PAY_AT_HOTEL")) {
                boolean early = ChronoUnit.DAYS.between(LocalDate.now(), b.in) > 1;
                b.refund = early ? b.amount : b.amount / 2;
            }
            b.status = "CANCELLED";
            try {
                save();
            } catch (IOException e) {
                b.status = "CONFIRMED";
                b.refund = 0;
                throw e;
            }
        }

        void move(Booking b, String from, String to) throws IOException {
            if (!b.status.equals(from)) throw new IllegalStateException("Booking status must be " + from);
            if (to.equals("CHECKED_IN") && (LocalDate.now().isBefore(b.in) || !LocalDate.now().isBefore(b.out)))
                throw new IllegalStateException("Check-in is allowed only during the stay dates.");
            b.status = to;
            try {
                save();
            } catch (IOException e) {
                b.status = from;
                throw e;
            }
        }

        private void save() throws IOException {
            List<String> lines = new ArrayList<>();
            for (Booking b : bookings) lines.add(b.toCsv());
            Path temp = Paths.get("bookings.tmp");
            Files.write(temp, lines, StandardCharsets.UTF_8);
            Files.move(temp, bookingFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    // ---------- GUI ----------
    static final Color NAVY = new Color(14, 23, 42);
    static final Color GOLD = new Color(201, 162, 79);
    static final Color CREAM = new Color(247, 244, 237);
    static final Color RED = new Color(160, 50, 50);

    static Font serif(int size) { return new Font("Serif", Font.BOLD, size); }

    static JLabel label(String text, Font font, Color color) {
        JLabel l = new JLabel(text);
        if (font != null) l.setFont(font);
        l.setForeground(color);
        return l;
    }

    static JButton button(String text, Color bg, Color fg, Runnable action) {
        JButton b = new JButton(text);
        b.setBackground(bg);
        b.setForeground(fg);
        b.setFont(new Font("SansSerif", Font.BOLD, 13));
        b.setContentAreaFilled(false);
        b.setOpaque(true);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createEmptyBorder(10, 18, 10, 18));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e -> action.run());
        return b;
    }

    static JPanel panel(LayoutManager layout, Color bg) {
        JPanel p = new JPanel(layout);
        p.setBackground(bg);
        return p;
    }

    static boolean popup(Component owner, String text, boolean ask) {
        boolean good = text.contains("success") || text.contains("saved") || text.startsWith("Booking cancelled");
        String title = ask ? "\u2753  Please Confirm" : good ? "\u2713  Success" : "\u26A0  Attention";
        JDialog d = new JDialog(SwingUtilities.getWindowAncestor(owner) instanceof Window && !(owner instanceof Window)
                ? SwingUtilities.getWindowAncestor(owner) : (Window) owner, Dialog.ModalityType.APPLICATION_MODAL);
        Banner head = new Banner(NAVY, good ? new Color(30, 100, 70) : ask ? new Color(112, 82, 34) : RED);
        head.add(label(title, serif(22), Color.WHITE));
        JLabel body = label("<html><div style='width:260px;text-align:center'>"
                + text.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>") + "</div></html>",
                new Font("SansSerif", Font.PLAIN, 14), NAVY);
        body.setHorizontalAlignment(SwingConstants.CENTER);
        body.setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));
        boolean[] yes = {false};
        JPanel actions = panel(new FlowLayout(), CREAM);
        actions.add(button(ask ? "Yes, Continue" : "OK", GOLD, NAVY, () -> { yes[0] = true; d.dispose(); }));
        if (ask) actions.add(button("No", Color.WHITE, NAVY, d::dispose));
        JPanel root = panel(new BorderLayout(), Color.WHITE);
        root.setBorder(BorderFactory.createLineBorder(GOLD, 2));
        root.add(head, BorderLayout.NORTH);
        root.add(body);
        root.add(actions, BorderLayout.SOUTH);
        d.setUndecorated(true);
        d.add(root);
        d.pack();
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
        return yes[0];
    }

    static class Banner extends JPanel {
        final Color from, to;
        Banner(Color from, Color to) {
            this.from = from;
            this.to = to;
            setLayout(new GridLayout(0, 1));
            setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
        }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setPaint(new GradientPaint(0, 0, from, getWidth(), getHeight(), to));
            g2.fillRect(0, 0, getWidth(), getHeight());
            g2.dispose();
        }
    }

    // Premium date button with popup calendar
    static class DateField extends JButton {
        private LocalDate date;
        Runnable onChange = () -> { };

        DateField(String title, LocalDate start) {
            putClientProperty("title", title);
            setBackground(CREAM);
            setContentAreaFilled(false);
            setOpaque(true);
            setFocusPainted(false);
            setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(GOLD, 2),
                    BorderFactory.createEmptyBorder(5, 16, 5, 16)));
            setDate(start);
            addActionListener(e -> open(java.time.YearMonth.from(date)));
        }

        LocalDate getDate() { return date; }

        void setDate(LocalDate d) {
            date = d;
            setText("<html><font color='#8a6d2f'>" + getClientProperty("title") + "</font><br><b>"
                    + d.format(java.time.format.DateTimeFormatter.ofPattern("EEE, dd MMM yyyy")) + "</b></html>");
        }

        private void open(java.time.YearMonth month) {
            JPopupMenu popup = new JPopupMenu();
            JPanel top = panel(new BorderLayout(), NAVY);
            JPanel days = panel(new GridLayout(0, 7, 2, 2), Color.WHITE);
            top.add(button("<", NAVY, GOLD, () -> { popup.setVisible(false); open(month.minusMonths(1)); }),
                    BorderLayout.WEST);
            JLabel name = label(month.getMonth() + " " + month.getYear(), serif(14), Color.WHITE);
            name.setHorizontalAlignment(SwingConstants.CENTER);
            top.add(name);
            top.add(button(">", NAVY, GOLD, () -> { popup.setVisible(false); open(month.plusMonths(1)); }),
                    BorderLayout.EAST);
            for (String d : new String[]{"Mo", "Tu", "We", "Th", "Fr", "Sa", "Su"}) {
                days.add(new JLabel(d, SwingConstants.CENTER));
            }
            for (int i = 1; i < month.atDay(1).getDayOfWeek().getValue(); i++) days.add(new JLabel());
            for (int i = 1; i <= month.lengthOfMonth(); i++) {
                LocalDate d = month.atDay(i);
                JButton b = button(String.valueOf(i), d.equals(date) ? GOLD : Color.WHITE, NAVY, () -> {
                    popup.setVisible(false);
                    setDate(d);
                    onChange.run();
                });
                b.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
                b.setEnabled(!d.isBefore(LocalDate.now()));
                days.add(b);
            }
            popup.add(top);
            popup.add(days);
            popup.show(this, 0, getHeight());
        }
    }

    static class App extends JFrame {
        private final Hotel hotel;
        private final CardLayout cards = new CardLayout();
        private final JPanel content = new JPanel(cards);
        private final JPanel home = panel(new BorderLayout(0, 20), CREAM);
        private final JPanel roomGrid = panel(new GridLayout(0, 3, 16, 16), CREAM);
        private final DateField inDate = new DateField("CHECK-IN", LocalDate.now());
        private final DateField outDate = new DateField("CHECK-OUT", LocalDate.now().plusDays(1));
        private final JLabel summary = new JLabel();
        private final JComboBox<String> sortBox =
                new JComboBox<>(new String[]{"Price: Low to High", "Price: High to Low"});
        private final JComboBox<String> categoryBox =
                new JComboBox<>(new String[]{"ALL", "STANDARD", "DELUXE", "SUITE"});
        private final JPanel analytics = panel(new BorderLayout(0, 16), CREAM);
        private final JTextField filter = new JTextField(18);
        private final DefaultTableModel table = new DefaultTableModel(
                new String[]{"ID", "Guest", "Room", "Check-in", "Check-out", "Amount", "Status"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        private final JTable bookingTable = new JTable(table);
        private LocalDate searchIn, searchOut;

        App(Hotel hotel) {
            super("The Royal Grand | Reservations");
            this.hotel = hotel;
            setDefaultCloseOperation(EXIT_ON_CLOSE);
            setSize(1100, 700);
            setMinimumSize(new Dimension(950, 600));
            setLocationRelativeTo(null);

            JPanel side = panel(new GridLayout(10, 1, 0, 8), NAVY);
            side.setBorder(BorderFactory.createEmptyBorder(20, 16, 20, 16));
            side.add(label("\u2605 THE ROYAL GRAND", serif(17), GOLD));
            side.add(label("Luxury Hotel & Suites", null, Color.LIGHT_GRAY));
            side.add(button("Dashboard", NAVY, Color.WHITE, () -> show("home")));
            side.add(button("Rooms & Booking", NAVY, Color.WHITE, () -> show("rooms")));
            side.add(button("Reservations", NAVY, Color.WHITE, () -> show("bookings")));
            side.add(button("Analytics", NAVY, Color.WHITE, () -> show("analytics")));
            add(side, BorderLayout.WEST);

            content.add(new JScrollPane(home), "home");
            content.add(roomsPage(), "rooms");
            content.add(bookingsPage(), "bookings");
            content.add(analytics, "analytics");
            add(content);
            search();
            show("home");
        }

        private void show(String page) {
            if (page.equals("home")) buildHome();
            if (page.equals("rooms")) search();
            if (page.equals("bookings")) refreshBookings();
            if (page.equals("analytics")) buildAnalytics();
            cards.show(content, page);
        }

        private void buildHome() {
            home.removeAll();
            home.setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));
            LocalDate today = LocalDate.now();
            Banner hero = new Banner(NAVY, new Color(112, 82, 34));
            hero.add(label("Welcome to The Royal Grand", serif(32), Color.WHITE));
            hero.add(label(today.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, dd MMMM yyyy")),
                    serif(16), GOLD));
            JPanel quick = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 4));
            quick.setOpaque(false);
            quick.add(button("Reserve a Room", GOLD, NAVY, () -> show("rooms")));
            quick.add(Box.createHorizontalStrut(10));
            quick.add(button("Manage Reservations", Color.WHITE, NAVY, () -> show("bookings")));
            hero.add(quick);
            home.add(hero, BorderLayout.NORTH);

            long occupied = 0, active = 0, value = 0, arrivals = 0;
            for (Booking b : hotel.bookings) {
                boolean ok = b.status.equals("CONFIRMED") || b.status.equals("CHECKED_IN");
                if (ok && b.out.isAfter(today)) active++;
                if (ok && b.in.equals(today)) arrivals++;
                if (ok && !b.in.isAfter(today) && b.out.isAfter(today)) occupied++;
                if (ok || b.status.equals("CHECKED_OUT")) value += b.amount;
                else if (!b.payMethod.equals("PAY_AT_HOTEL")) value += b.amount - b.refund;
            }
            JPanel stats = panel(new GridLayout(2, 3, 14, 14), CREAM);
            stats.add(stat("Rooms free tonight", (hotel.rooms.size() - occupied) + " / " + hotel.rooms.size()));
            stats.add(stat("Occupancy", (occupied * 100 / Math.max(1, hotel.rooms.size())) + "%"));
            stats.add(stat("Arrivals today", String.valueOf(arrivals)));
            stats.add(stat("Active reservations", String.valueOf(active)));
            stats.add(stat("Total bookings", String.valueOf(hotel.bookings.size())));
            stats.add(stat("Net booking value", "Rs " + value));
            home.add(stats);

            JPanel availability = box("Availability Tonight");
            for (Category c : Category.values()) {
                int total = (int) hotel.rooms.stream().filter(r -> r.category == c).count();
                int free = hotel.search(c, today, today.plusDays(1)).size();
                JProgressBar bar = new JProgressBar(0, Math.max(1, total));
                bar.setValue(free);
                bar.setForeground(GOLD);
                bar.setStringPainted(true);
                bar.setString(c + ": " + free + " of " + total + " free");
                availability.add(bar);
            }
            JPanel upcoming = box("Upcoming Arrivals");
            hotel.bookings.stream()
                    .filter(b -> b.status.equals("CONFIRMED") && !b.in.isBefore(today))
                    .sorted(Comparator.comparing((Booking b) -> b.in)).limit(3)
                    .forEach(b -> upcoming.add(label(b.in + "  |  Room " + b.room + "  |  " + b.guest,
                            null, NAVY)));
            if (upcoming.getComponentCount() == 1) upcoming.add(label("No upcoming arrivals", null, Color.GRAY));

            JPanel lower = panel(new GridLayout(1, 2, 14, 0), CREAM);
            lower.add(availability);
            lower.add(upcoming);
            home.add(lower, BorderLayout.SOUTH);
            home.revalidate();
            home.repaint();
        }

        private JPanel box(String title) {
            JPanel p = panel(new GridLayout(4, 1, 0, 8), Color.WHITE);
            p.setBorder(BorderFactory.createEmptyBorder(14, 18, 14, 18));
            p.add(label(title, serif(18), NAVY));
            return p;
        }

        private JPanel stat(String title, String value) {
            JPanel p = panel(new GridLayout(2, 1), Color.WHITE);
            p.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 5, 0, 0, GOLD),
                    BorderFactory.createEmptyBorder(16, 20, 16, 20)));
            p.add(label(title, null, Color.GRAY));
            p.add(label(value, serif(30), NAVY));
            return p;
        }

        private JPanel roomsPage() {
            JPanel bar = panel(new FlowLayout(FlowLayout.LEFT, 10, 8), Color.WHITE);
            bar.add(inDate);
            bar.add(outDate);
            bar.add(categoryBox);
            bar.add(sortBox);
            bar.add(button("Search", NAVY, GOLD, this::search));

            JPanel quick = panel(new FlowLayout(FlowLayout.LEFT, 10, 4), Color.WHITE);
            quick.add(button("Tonight", CREAM, NAVY, () -> stay(LocalDate.now(), 1)));
            quick.add(button("This Weekend", CREAM, NAVY, () -> stay(LocalDate.now().with(
                    java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SATURDAY)), 2)));
            quick.add(button("One Week", CREAM, NAVY, () -> stay(inDate.getDate(), 7)));
            summary.setFont(serif(15));
            summary.setForeground(NAVY);
            quick.add(summary);

            inDate.onChange = () -> {
                if (!outDate.getDate().isAfter(inDate.getDate())) outDate.setDate(inDate.getDate().plusDays(1));
                search();
            };
            outDate.onChange = this::search;
            categoryBox.addActionListener(e -> search());
            sortBox.addActionListener(e -> search());

            JPanel filters = new JPanel(new GridLayout(2, 1));
            filters.add(bar);
            filters.add(quick);

            JPanel holder = panel(new BorderLayout(), CREAM);
            holder.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));
            holder.add(roomGrid, BorderLayout.NORTH);
            JScrollPane scroll = new JScrollPane(holder);
            scroll.getVerticalScrollBar().setUnitIncrement(16);

            JPanel page = new JPanel(new BorderLayout());
            page.add(filters, BorderLayout.NORTH);
            page.add(scroll);
            return page;
        }

        private void stay(LocalDate in, int nights) {
            inDate.setDate(in);
            outDate.setDate(in.plusDays(nights));
            search();
        }

        private void search() {
            roomGrid.removeAll();
            LocalDate in = inDate.getDate(), out = outDate.getDate();
            searchIn = in;
            searchOut = out;
            if (in.isBefore(LocalDate.now()) || !out.isAfter(in)) {
                summary.setText("Please choose a check-out date after check-in.");
            } else {
                String choice = (String) categoryBox.getSelectedItem();
                Category category = choice.equals("ALL") ? null : Category.valueOf(choice);
                List<Room> found = hotel.search(category, in, out);
                Comparator<Room> byPrice = Comparator.comparingInt(r -> r.category.rate);
                found.sort(sortBox.getSelectedIndex() == 0 ? byPrice : byPrice.reversed());
                for (Room r : found) roomGrid.add(roomCard(r));
                summary.setText(ChronoUnit.DAYS.between(in, out) + " night(s)  |  "
                        + found.size() + " room(s) available");
            }
            roomGrid.revalidate();
            roomGrid.repaint();
        }

        private JPanel roomCard(Room r) {
            boolean suite = r.category == Category.SUITE, deluxe = r.category == Category.DELUXE;
            Color accent = suite ? new Color(130, 96, 36) : deluxe ? new Color(90, 36, 92) : new Color(24, 86, 108);
            String[] items = suite ? new String[]{"King bed + living area", "Private bathtub", "Up to 4 guests"}
                    : deluxe ? new String[]{"Queen bed + city view", "Mini bar", "Up to 3 guests"}
                    : new String[]{"Comfortable double bed", "AC, TV and Wi-Fi", "Up to 2 guests"};
            Banner top = new Banner(NAVY, accent);
            top.add(label(suite ? "\u2605\u2605\u2605\u2605\u2605" : deluxe ? "\u2605\u2605\u2605\u2605"
                    : "\u2605\u2605\u2605", null, GOLD));
            top.add(label(r.category.name(), serif(24), Color.WHITE));
            top.add(label("Room " + r.number + "  |  Available", null, new Color(170, 230, 185)));

            JPanel list = panel(new GridLayout(0, 1, 0, 4), Color.WHITE);
            for (String item : items) list.add(label("\u2713  " + item, null, Color.DARK_GRAY));
            JPanel price = panel(new GridLayout(0, 1), CREAM);
            price.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(GOLD),
                    BorderFactory.createEmptyBorder(8, 10, 8, 10)));
            price.add(label("Rs " + r.category.rate + " / night", serif(22), NAVY));
            price.add(label("Stay total: Rs " + hotel.total(r, searchIn, searchOut), null, Color.GRAY));

            JPanel body = panel(new BorderLayout(0, 10), Color.WHITE);
            body.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
            body.add(list, BorderLayout.NORTH);
            body.add(price);
            body.add(button("Book Now", GOLD, NAVY, () -> book(r)), BorderLayout.SOUTH);
            JPanel card = new JPanel(new BorderLayout());
            card.add(top, BorderLayout.NORTH);
            card.add(body);
            card.setBorder(BorderFactory.createLineBorder(GOLD, 2));
            return card;
        }

        private void field(JPanel body, String title, JComponent input) {
            body.add(label(title, null, Color.GRAY));
            body.add(input);
        }

        private String clean(JTextField t) {
            return t.getText().replaceAll("[,\\r\\n]+", " ").trim();
        }

        private void book(Room room) {
            LocalDate in = searchIn;
            JDialog dialog = new JDialog(this, "Complete Your Reservation", true);
            Banner head = new Banner(NAVY, new Color(112, 82, 34));
            head.add(label(room.category + " ROOM " + room.number, serif(24), GOLD));
            head.add(label("Check-in: " + in, null, Color.WHITE));

            int max = room.category == Category.SUITE ? 4 : room.category == Category.DELUXE ? 3 : 2;
            JSpinner nights = new JSpinner(new SpinnerNumberModel(
                    (int) Math.min(30, ChronoUnit.DAYS.between(in, searchOut)), 1, 30, 1));
            JSpinner guests = new JSpinner(new SpinnerNumberModel(1, 1, max, 1));
            JTextField name = new JTextField(24), phone = new JTextField(), email = new JTextField();
            JTextField idLast = new JTextField(), note = new JTextField(), payInfo = new JTextField();
            JComboBox<String> idType = new JComboBox<>(new String[]{"Aadhaar", "Passport", "Driving Licence"});
            JComboBox<String> method = new JComboBox<>(new String[]{"CARD", "UPI", "PAY_AT_HOTEL"});

            // name, price, per night, per guest
            Object[][] menu = {{"Breakfast", 350, true, true}, {"Lunch", 500, true, true},
                    {"Dinner", 600, true, true}, {"Extra bed", 600, true, false},
                    {"Airport pickup", 800, false, false}, {"Laundry", 300, false, false},
                    {"Spa session", 1500, false, true}, {"Late check-out", 700, false, false}};
            JCheckBox[] boxes = new JCheckBox[menu.length];
            JLabel stay = label("", null, NAVY);
            JLabel total = label("", serif(24), NAVY);
            java.util.function.IntSupplier cost = () -> {
                int n = (Integer) nights.getValue(), g = (Integer) guests.getValue();
                int sum = n * room.category.rate;
                for (int i = 0; i < menu.length; i++) {
                    if (boxes[i].isSelected()) {
                        sum += (Integer) menu[i][1] * ((Boolean) menu[i][2] ? n : 1)
                                * ((Boolean) menu[i][3] ? g : 1);
                    }
                }
                return sum;
            };
            Runnable update = () -> {
                LocalDate out = in.plusDays((Integer) nights.getValue());
                stay.setText("Check-out: " + out + (hotel.isFree(room.number, in, out)
                        ? "  (available)" : "  (NOT available)"));
                total.setText("TOTAL   Rs " + cost.getAsInt());
            };

            JPanel body = panel(new GridLayout(0, 1, 0, 3), Color.WHITE);
            body.setBorder(BorderFactory.createEmptyBorder(12, 26, 12, 26));
            section(body, "YOUR STAY");
            field(body, "Number of nights", nights);
            body.add(stay);
            field(body, "Guests (max " + max + ")", guests);
            section(body, "GUEST DETAILS");
            field(body, "Full name", name);
            field(body, "Phone (10 digits)", phone);
            field(body, "Email", email);
            field(body, "ID proof type", idType);
            field(body, "ID last 4 characters only", idLast);
            section(body, "MEALS & SERVICES");
            for (int i = 0; i < menu.length; i++) {
                String unit = (Boolean) menu[i][3] ? " / guest" : "";
                if ((Boolean) menu[i][2]) unit += " / night";
                boxes[i] = new JCheckBox(menu[i][0] + "  (Rs " + menu[i][1] + unit + ")");
                boxes[i].setBackground(Color.WHITE);
                boxes[i].addActionListener(e -> update.run());
                body.add(boxes[i]);
            }
            field(body, "Special request (optional)", note);
            section(body, "PAYMENT (DEMO)");
            body.add(method);
            field(body, "Test card (16 digits) or test UPI ID, never a real card", payInfo);
            body.add(total);
            method.addActionListener(e -> payInfo.setEnabled(method.getSelectedIndex() != 2));
            nights.addChangeListener(e -> update.run());
            guests.addChangeListener(e -> update.run());
            update.run();

            JPanel actions = panel(new FlowLayout(), CREAM);
            actions.add(button("Confirm Reservation", GOLD, NAVY, () -> {
                String pay = (String) method.getSelectedItem();
                String info = payInfo.getText().trim();
                boolean paid = pay.equals("CARD") ? info.replace(" ", "").matches("\\d{16}")
                        : !pay.equals("UPI") || info.matches("[\\w.-]+@\\w+");
                String error = clean(name).isEmpty() ? "Please enter the guest name."
                        : !phone.getText().trim().matches("\\d{10}") ? "Phone number must be 10 digits."
                        : !clean(email).matches("[^@ ]+@[^@ ]+\\.[^@ ]+") ? "Please enter a valid email."
                        : !clean(idLast).matches("[A-Za-z0-9]{4}") ? "Enter the last 4 characters of the ID."
                        : !paid ? "Invalid test payment details." : null;
                if (error != null) {
                    popup(dialog, error, false);
                    return;
                }
                Booking b = new Booking();
                b.guest = clean(name);
                b.phone = phone.getText().trim();
                b.email = clean(email);
                b.in = in;
                b.out = in.plusDays((Integer) nights.getValue());
                b.guests = String.valueOf(guests.getValue());
                b.idProof = idType.getSelectedItem() + " ****" + clean(idLast);
                List<String> chosen = new ArrayList<>();
                for (int i = 0; i < menu.length; i++) if (boxes[i].isSelected()) chosen.add((String) menu[i][0]);
                if (!chosen.isEmpty()) b.services = String.join(" + ", chosen);
                if (!clean(note).isEmpty()) b.note = clean(note);
                b.payMethod = pay;
                b.amount = cost.getAsInt();
                try {
                    hotel.book(room, b);
                    dialog.dispose();
                    search();
                    showReceipt(b);
                } catch (IOException | IllegalStateException e) {
                    popup(dialog, "Booking failed: " + e.getMessage(), false);
                }
            }));
            actions.add(button("Cancel", Color.WHITE, NAVY, dialog::dispose));

            JScrollPane scroll = new JScrollPane(body);
            scroll.getVerticalScrollBar().setUnitIncrement(16);
            dialog.add(head, BorderLayout.NORTH);
            dialog.add(scroll);
            dialog.add(actions, BorderLayout.SOUTH);
            dialog.setSize(500, 680);
            dialog.setLocationRelativeTo(this);
            dialog.setVisible(true);
        }

        private JPanel bookingsPage() {
            Banner head = new Banner(NAVY, new Color(112, 82, 34));
            head.add(label("Guest Reservations", serif(26), Color.WHITE));
            head.add(label("Double-click a booking to view full guest details", null, GOLD));
            JPanel bar = panel(new FlowLayout(FlowLayout.LEFT, 12, 10), Color.WHITE);
            bar.add(label("Guest / ID", null, Color.GRAY));
            bar.add(filter);
            bar.add(button("Search", NAVY, GOLD, this::refreshBookings));
            JPanel top = new JPanel(new BorderLayout());
            top.add(head, BorderLayout.NORTH);
            top.add(bar);

            bookingTable.setRowHeight(40);
            bookingTable.setShowVerticalLines(false);
            bookingTable.setGridColor(new Color(230, 222, 205));
            bookingTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            bookingTable.getTableHeader().setPreferredSize(new Dimension(0, 38));
            bookingTable.getTableHeader().setFont(serif(14));
            bookingTable.getTableHeader().setBackground(NAVY);
            bookingTable.getTableHeader().setForeground(GOLD);
            bookingTable.setDefaultRenderer(Object.class, new javax.swing.table.DefaultTableCellRenderer() {
                @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel,
                        boolean focus, int row, int col) {
                    super.getTableCellRendererComponent(t, v, sel, false, row, col);
                    setHorizontalAlignment(CENTER);
                    setBackground(sel ? new Color(240, 225, 185) : row % 2 == 0 ? Color.WHITE : CREAM);
                    setForeground("CONFIRMED".equals(v) ? new Color(30, 130, 76)
                            : "CANCELLED".equals(v) ? RED : "CHECKED_IN".equals(v) ? new Color(170, 110, 20) : NAVY);
                    return this;
                }
            });
            bookingTable.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (e.getClickCount() == 2 && bookingTable.getSelectedRow() >= 0) showReceipt(selected());
                }
            });

            JPanel actions = panel(new FlowLayout(), CREAM);
            actions.add(button("View Guest Details", GOLD, NAVY, () -> {
                Booking bk = selected();
                if (bk != null) showReceipt(bk);
            }));
            actions.add(button("Check-In", new Color(30, 110, 76), Color.WHITE,
                    () -> frontDesk("CONFIRMED", "CHECKED_IN")));
            actions.add(button("Check-Out", NAVY, GOLD, () -> frontDesk("CHECKED_IN", "CHECKED_OUT")));
            actions.add(button("Cancel Booking", RED, Color.WHITE, this::cancel));

            JPanel page = new JPanel(new BorderLayout());
            page.add(top, BorderLayout.NORTH);
            page.add(new JScrollPane(bookingTable));
            page.add(actions, BorderLayout.SOUTH);
            return page;
        }

        private void refreshBookings() {
            table.setRowCount(0);
            String q = filter.getText().trim().toLowerCase();
            for (Booking b : hotel.bookings) {
                if ((b.id + " " + b.guest).toLowerCase().contains(q)) {
                    table.addRow(new Object[]{b.id, b.guest, b.room, b.in, b.out, "Rs " + b.amount, b.status});
                }
            }
        }

        private Booking selected() {
            int row = bookingTable.getSelectedRow();
            if (row < 0) {
                message("Select a booking first.");
                return null;
            }
            Object id = table.getValueAt(row, 0);
            return hotel.bookings.stream().filter(b -> b.id.equals(id)).findFirst().orElse(null);
        }

        private void showReceipt(Booking b) {
            long nights = Math.max(1, ChronoUnit.DAYS.between(b.in, b.out));
            String category = hotel.rooms.stream().filter(r -> r.number == b.room)
                    .map(r -> r.category.name()).findFirst().orElse("ROOM");
            boolean confirmed = !b.status.equals("CANCELLED");
            boolean atHotel = b.payMethod.equals("PAY_AT_HOTEL");

            Banner head = new Banner(NAVY, new Color(92, 70, 38));
            head.add(centered("\u2605 \u2605 \u2605 \u2605 \u2605", null, GOLD));
            head.add(centered("THE ROYAL GRAND", serif(28), Color.WHITE));
            head.add(centered("Luxury Hotel & Suites", serif(14), GOLD));
            head.add(centered("RESERVATION " + b.status.replace("_", " "),
                    new Font("SansSerif", Font.BOLD, 13),
                    confirmed ? new Color(140, 220, 160) : new Color(255, 160, 150)));

            JPanel body = panel(new GridLayout(0, 1, 0, 3), Color.WHITE);
            body.setBorder(BorderFactory.createEmptyBorder(14, 28, 18, 28));
            section(body, "GUEST");
            receiptRow(body, "Booking ID", b.id);
            receiptRow(body, "Name", b.guest);
            receiptRow(body, "Phone", b.phone);
            receiptRow(body, "Email", b.email);
            receiptRow(body, "ID proof", b.idProof);
            receiptRow(body, "Guests", b.guests);
            section(body, "YOUR STAY");
            receiptRow(body, "Room", b.room + " - " + category);
            receiptRow(body, "Check-in", b.in.toString());
            receiptRow(body, "Check-out", b.out.toString());
            receiptRow(body, "Stay", nights + " night(s)");
            for (String service : b.services.split(" \\+ ")) receiptRow(body, "Service", service);
            receiptRow(body, "Request", b.note);
            section(body, "BILL");
            int base = hotel.rooms.stream().filter(r -> r.number == b.room)
                    .map(r -> (int) (r.category.rate * nights)).findFirst().orElse(b.amount);
            receiptRow(body, "Room charges (" + nights + " night(s))", "Rs " + base);
            if (b.amount > base) receiptRow(body, "Meals & services", "Rs " + (b.amount - base));
            receiptRow(body, "Payment", atHotel ? "Pay at Hotel" : b.payMethod + " (demo)");
            if (!confirmed) receiptRow(body, "Refund", "Rs " + b.refund);
            JLabel total = centered("TOTAL   Rs " + b.amount, serif(24), NAVY);
            total.setBorder(BorderFactory.createMatteBorder(2, 0, 2, 0, GOLD));
            body.add(total);
            body.add(centered("Thank you. We look forward to welcoming you.", serif(13), Color.GRAY));

            JPanel paper = panel(new BorderLayout(), Color.WHITE);
            paper.setBorder(BorderFactory.createLineBorder(GOLD, 3));
            paper.add(head, BorderLayout.NORTH);
            paper.add(body);

            JDialog dialog = new JDialog(this, "Receipt " + b.id, true);
            JPanel actions = panel(new FlowLayout(), CREAM);
            actions.add(button("Print", NAVY, GOLD, () -> print(paper)));
            actions.add(button("Save as Image", GOLD, NAVY, () -> saveImage(paper, b.id)));
            actions.add(button("Close", Color.WHITE, NAVY, dialog::dispose));

            JScrollPane scroll = new JScrollPane(paper);
            scroll.getVerticalScrollBar().setUnitIncrement(16);
            dialog.add(scroll);
            dialog.add(actions, BorderLayout.SOUTH);
            dialog.pack();
            dialog.setSize(Math.max(460, dialog.getWidth() + 20), Math.min(680, dialog.getHeight()));
            dialog.setLocationRelativeTo(this);
            dialog.setVisible(true);
        }

        private JLabel centered(String text, Font font, Color color) {
            JLabel l = label(text, font, color);
            l.setHorizontalAlignment(SwingConstants.CENTER);
            return l;
        }

        private void section(JPanel body, String title) {
            JLabel l = label(title, new Font("SansSerif", Font.BOLD, 11), GOLD);
            l.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(225, 217, 200)));
            l.setVerticalAlignment(SwingConstants.BOTTOM);
            body.add(l);
        }

        private void receiptRow(JPanel body, String key, String value) {
            JPanel p = panel(new BorderLayout(20, 0), Color.WHITE);
            p.add(label(key, null, Color.GRAY), BorderLayout.WEST);
            p.add(label(value, new Font("SansSerif", Font.BOLD, 13), NAVY), BorderLayout.EAST);
            body.add(p);
        }

        private void saveImage(JComponent paper, String id) {
            java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(
                    paper.getWidth() * 2, paper.getHeight() * 2, java.awt.image.BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            g.scale(2, 2);
            paper.printAll(g);
            g.dispose();
            java.io.File file = new java.io.File("receipt_" + id + ".png");
            try {
                javax.imageio.ImageIO.write(image, "png", file);
                message("Receipt saved: " + file.getAbsolutePath());
            } catch (IOException e) {
                message("Could not save receipt: " + e.getMessage());
            }
        }

        private void print(JComponent paper) {
            java.awt.print.PrinterJob job = java.awt.print.PrinterJob.getPrinterJob();
            job.setPrintable((g, format, index) -> {
                if (index > 0) return java.awt.print.Printable.NO_SUCH_PAGE;
                Graphics2D g2 = (Graphics2D) g;
                g2.translate(format.getImageableX(), format.getImageableY());
                double scale = Math.min(1, Math.min(format.getImageableWidth() / paper.getWidth(),
                        format.getImageableHeight() / paper.getHeight()));
                g2.scale(scale, scale);
                paper.printAll(g2);
                return java.awt.print.Printable.PAGE_EXISTS;
            });
            if (!job.printDialog()) return;
            try {
                job.print();
            } catch (java.awt.print.PrinterException e) {
                message("Printing failed: " + e.getMessage());
            }
        }

        private void frontDesk(String from, String to) {
            Booking b = selected();
            if (b == null) return;
            try {
                hotel.move(b, from, to);
                refreshBookings();
                message("Status updated successfully: " + to.replace("_", " "));
            } catch (IOException | IllegalStateException e) {
                message(e.getMessage());
            }
        }

        private void buildAnalytics() {
            analytics.removeAll();
            analytics.setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));
            Banner head = new Banner(NAVY, new Color(112, 82, 34));
            head.add(label("Hotel Analytics", serif(28), Color.WHITE));
            head.add(label("Booking value by room category (cancelled bookings excluded)", null, GOLD));
            analytics.add(head, BorderLayout.NORTH);

            Category[] types = Category.values();
            long[] value = new long[types.length];
            for (Booking b : hotel.bookings) {
                if (b.status.equals("CANCELLED")) continue;
                for (Room r : hotel.rooms) {
                    if (r.number == b.room) value[r.category.ordinal()] += b.amount;
                }
            }
            long max = Math.max(1, Arrays.stream(value).max().getAsLong());
            JPanel chart = new JPanel() {
                @Override protected void paintComponent(Graphics g) {
                    super.paintComponent(g);
                    int slot = getWidth() / types.length;
                    for (int i = 0; i < types.length; i++) {
                        int h = (int) ((getHeight() - 80) * value[i] / max);
                        int x = i * slot + slot / 4, y = getHeight() - 40 - h;
                        g.setColor(i % 2 == 0 ? NAVY : GOLD);
                        g.fillRect(x, y, slot / 2, h);
                        g.setColor(NAVY);
                        g.setFont(serif(15));
                        g.drawString("Rs " + value[i], x, y - 8);
                        g.drawString(types[i].name(), x, getHeight() - 16);
                    }
                }
            };
            chart.setBackground(Color.WHITE);
            analytics.add(chart);

            JPanel actions = panel(new FlowLayout(), CREAM);
            actions.add(button("Export Report (CSV)", GOLD, NAVY, this::export));
            analytics.add(actions, BorderLayout.SOUTH);
            analytics.revalidate();
            analytics.repaint();
        }

        private void export() {
            List<String> lines = new ArrayList<>();
            lines.add("ID,Guest,Room,CheckIn,CheckOut,Amount,Payment,Status,Refund");
            for (Booking b : hotel.bookings) {
                String guest = b.guest.matches("[=+\\-@].*") ? "'" + b.guest : b.guest;
                lines.add(b.id + "," + guest + "," + b.room + "," + b.in + "," + b.out + ","
                        + b.amount + "," + b.payMethod + "," + b.status + "," + b.refund);
            }
            Path file = Paths.get("bookings_report.csv");
            try {
                Files.write(file, lines, StandardCharsets.UTF_8);
                message("Report saved: " + file.toAbsolutePath());
            } catch (IOException e) {
                message("Could not export: " + e.getMessage());
            }
        }

        private void cancel() {
            Booking b = selected();
            if (b == null || !popup(this, "Cancel booking " + b.id + "?", true)) return;
            try {
                hotel.cancel(b);
                message("Booking cancelled. Refund: Rs " + b.refund);
                refreshBookings();
            } catch (IOException | IllegalStateException e) {
                message("Could not cancel: " + e.getMessage());
            }
        }

        private void message(String text) {
            popup(this, text, false);
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                new App(new Hotel()).setVisible(true);
            } catch (Exception e) {
                JOptionPane.showMessageDialog(null, "Could not load hotel data: " + e.getMessage());
            }
        });
    }
}