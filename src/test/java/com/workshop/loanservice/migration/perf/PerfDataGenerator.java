package com.workshop.loanservice.migration.perf;

import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Benchmark data in the legacy format only (proposal section 7.8, P1): VARCHAR values, MM/dd/yyyy dates, amounts
 * with commas and short codes. A fixed seed gives the same rows every time. Every row is valid (R4 test-data rule)
 * and raises no data-quality finding; the modern data comes only from the real migration utility.
 */
public final class PerfDataGenerator {

    public static final long SEED = 20251202L;

    public record Tier(String name, int borrowers, int products, int loans, int paymentsPerLoan) {

        public static final Tier SMALL = new Tier("small", 1_000, 20, 2_000, 12);
        public static final Tier MEDIUM = new Tier("medium", 5_000, 50, 10_000, 12);

        public static Tier of(String name) {
            return switch (name) {
                case "small" -> SMALL;
                case "medium" -> MEDIUM;
                default -> throw new IllegalArgumentException("app.perf.scale must be small or medium, was " + name);
            };
        }

        public int payments() {
            return loans * paymentsPerLoan;
        }
    }

    public record Dataset(List<Object[]> borrowers, List<Object[]> products, List<Object[]> loans, List<Object[]> payments) {

        boolean sameAs(Dataset other) {
            return same(borrowers, other.borrowers) && same(products, other.products)
                    && same(loans, other.loans) && same(payments, other.payments);
        }

        private static boolean same(List<Object[]> a, List<Object[]> b) {
            if (a.size() != b.size()) {
                return false;
            }
            for (int i = 0; i < a.size(); i++) {
                if (!Arrays.equals(a.get(i), b.get(i))) {
                    return false;
                }
            }
            return true;
        }
    }

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy");
    private static final String[] FIRST = {"James", "Sarah", "Michael", "Emily", "Robert", "Linda", "David", "Maria",
            "John", "Priya", "Daniel", "Aisha", "Kevin", "Laura", "Carlos", "Nina"};
    private static final String[] LAST = {"Mitchell", "Chen", "Torres", "Johnson", "Williams", "Patel", "Garcia", "Brown",
            "Nguyen", "Smith", "Okafor", "Silva", "Kim", "Murphy", "Rossi", "Haddad"};
    private static final String[][] CITIES = {{"Springfield", "IL", "62701"}, {"Portland", "OR", "97201"},
            {"Austin", "TX", "78701"}, {"Denver", "CO", "80202"}, {"Phoenix", "AZ", "85001"}, {"Columbus", "OH", "43004"}};
    private static final String[] EMPLOYMENT = {"EMPLOYED", "EMPLOYED", "EMPLOYED", "SELF-EMP", "RETIRED"};
    private static final String[] PROPERTY = {"SFR", "SFR", "CND", "MFR", "TWN"};
    private static final String[][] PRODUCT_TYPES = {{"FXD", "360", "FIXED"}, {"FXD", "180", "FIXED"},
            {"ARM", "360", "VARIABLE"}, {"FHA", "360", "FIXED"}, {"VA", "360", "FIXED"}};

    private final DecimalFormat money = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
    private final DecimalFormat whole = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.US));

    public Dataset generate(Tier tier, long seed) {
        Random random = new Random(seed);
        List<Object[]> borrowers = new ArrayList<>();
        List<String[]> names = new ArrayList<>();
        List<String> phones = new ArrayList<>();
        for (int i = 0; i < tier.borrowers(); i++) {
            String first = FIRST[random.nextInt(FIRST.length)];
            String last = LAST[random.nextInt(LAST.length)];
            String[] city = CITIES[random.nextInt(CITIES.length)];
            String phone = String.format("%03d-555-%04d", 200 + random.nextInt(700), random.nextInt(10_000));
            LocalDate created = LocalDate.of(2014, 1, 1).plusDays(random.nextInt(3_000));
            names.add(new String[] {first, last});
            phones.add(phone);
            borrowers.add(new Object[] {borrowerId(i), first, last,
                    blank(random, String.valueOf((char) ('A' + random.nextInt(26)))),
                    String.format("ENC_P_%06d", i),
                    date(LocalDate.of(1950, 1, 1).plusDays(random.nextInt(18_000))),
                    (100 + random.nextInt(9_000)) + " Main Street",
                    random.nextInt(10) < 3 ? "Unit " + (1 + random.nextInt(40)) : null,
                    city[0], city[1], city[2], phone,
                    blank(random, first.toLowerCase(Locale.ROOT) + "." + i + "@email.com"),
                    String.valueOf(580 + random.nextInt(271)),
                    blank(random, EMPLOYMENT[random.nextInt(EMPLOYMENT.length)]),
                    whole.format(30_000 + 500L * random.nextInt(400)),
                    date(created), date(created.plusDays(random.nextInt(1_000))),
                    random.nextInt(100) < 97 ? "ACT" : "INA", "PRI"});
        }

        List<Object[]> products = new ArrayList<>();
        List<String[]> productTerms = new ArrayList<>();
        for (int i = 0; i < tier.products(); i++) {
            String[] type = PRODUCT_TYPES[i % PRODUCT_TYPES.length];
            String code = String.format("PRD%03d", i + 1);
            productTerms.add(new String[] {code, type[1]});
            products.add(new Object[] {code, type[1] + "-month " + type[0] + " product " + (i + 1), type[0], type[1],
                    type[2], whole.format(25_000), whole.format(1_500_000), i % 10 == 9 ? "INA" : "ACT",
                    "01/01/2015", "12/31/2099"});
        }

        List<Object[]> loans = new ArrayList<>();
        List<Object[]> payments = new ArrayList<>();
        long paymentNumber = 0;
        for (int i = 0; i < tier.loans(); i++) {
            int borrower = i < tier.borrowers() ? i : random.nextInt(tier.borrowers());
            String[] product = productTerms.get(random.nextInt(productTerms.size()));
            int term = Integer.parseInt(product[1]);
            LocalDate origination = LocalDate.of(2014, 1, 1 + random.nextInt(28)).plusMonths(random.nextInt(108));
            BigDecimal original = BigDecimal.valueOf(50_000 + 1_000L * random.nextInt(900));
            BigDecimal rate = BigDecimal.valueOf(2_500 + 125L * random.nextInt(41), 3);
            BigDecimal monthly = monthlyPayment(original, rate, term);
            BigDecimal balance = original.multiply(BigDecimal.valueOf(55 + random.nextInt(44)))
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            int roll = random.nextInt(100);
            String status = roll < 85 ? "ACT" : roll < 92 ? "CLO" : roll < 96 ? "DFT" : "FRB";
            int delinquency = switch (status) {
                case "DFT" -> 31 + random.nextInt(150);
                case "FRB" -> random.nextInt(61);
                default -> 0;
            };
            String[] city = CITIES[random.nextInt(CITIES.length)];
            String phoneLast4 = phones.get(borrower).substring(phones.get(borrower).length() - 4);
            String ssnLast4 = String.format("%04d", (Integer.parseInt(phoneLast4) + 1 + random.nextInt(9_000)) % 10_000);
            String number = "LN-" + origination.getYear() + "-" + String.format("%05d", i + 1);
            LocalDate start = LocalDate.of(2023, 1, origination.getDayOfMonth()).plusMonths(random.nextInt(24));
            loans.add(new Object[] {number, borrowerId(borrower), names.get(borrower)[0], names.get(borrower)[1], ssnLast4,
                    product[0], whole.format(original), money.format(balance), rate.toPlainString(), product[1],
                    money.format(monthly), date(origination), date(origination.plusMonths(term)),
                    date(origination.plusMonths(1)), date(start.plusMonths(tier.paymentsPerLoan())), status,
                    String.valueOf(delinquency), blank(random, money.format(BigDecimal.valueOf(50_000 + random.nextInt(800_000), 2))),
                    blank(random, BigDecimal.valueOf(500 + random.nextInt(450), 1).toPlainString()),
                    (100 + random.nextInt(9_000)) + " Oak Avenue", city[0], city[1], city[2],
                    blank(random, PROPERTY[random.nextInt(PROPERTY.length)]),
                    whole.format(original.multiply(BigDecimal.valueOf(1.25)).setScale(0, RoundingMode.HALF_UP)),
                    date(origination.minusDays(10)), date(start)});
            BigDecimal interest = balance.multiply(rate).divide(BigDecimal.valueOf(1_200), 2, RoundingMode.HALF_UP);
            BigDecimal basePrincipal = monthly.subtract(interest).max(BigDecimal.valueOf(50));
            for (int k = 0; k < tier.paymentsPerLoan(); k++) {
                LocalDate paid = start.plusMonths(k);
                int typeRoll = random.nextInt(100);
                String type = typeRoll < 90 ? "REG" : typeRoll < 94 ? "EXT" : typeRoll < 97 ? "PRT" : "PRE";
                BigDecimal principal = switch (type) {
                    case "EXT" -> basePrincipal.add(BigDecimal.valueOf(100 + random.nextInt(900)));
                    case "PRT" -> basePrincipal.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
                    case "PRE" -> basePrincipal.add(BigDecimal.valueOf(5_000 + random.nextInt(20_000)));
                    default -> basePrincipal;
                };
                BigDecimal escrow = BigDecimal.valueOf(15_000 + random.nextInt(45_000), 2);
                int statusRoll = random.nextInt(100);
                String paymentStatus = statusRoll < 94 ? "PST" : statusRoll < 97 ? "PND" : statusRoll < 99 ? "REV" : "NSF";
                String id = "PMT-" + paid.getYear() + String.format("%02d%07d", paid.getMonthValue(), ++paymentNumber);
                payments.add(new Object[] {id, number, date(paid), money.format(principal.add(interest).add(escrow)),
                        money.format(principal), money.format(interest), money.format(escrow), "0.00", type, paymentStatus,
                        date(paid.minusDays(random.nextInt(3))), date(paid), date(paid), date(paid)});
            }
        }
        return new Dataset(borrowers, products, loans, payments);
    }

    /** Replaces every LEGACY row with the dataset. */
    public void write(JdbcTemplate legacy, Dataset data) {
        List.of("CDW_PMT_HIST", "CDW_LN_ACCT", "CDW_LN_PROD", "CDW_BORR_MSTR").forEach(t -> legacy.update("DELETE FROM LEGACY." + t));
        insert(legacy, "CDW_BORR_MSTR", data.borrowers());
        insert(legacy, "CDW_LN_PROD", data.products());
        insert(legacy, "CDW_LN_ACCT", data.loans());
        insert(legacy, "CDW_PMT_HIST", data.payments());
    }

    private static void insert(JdbcTemplate legacy, String table, List<Object[]> rows) {
        String marks = String.join(", ", java.util.Collections.nCopies(rows.get(0).length, "?"));
        for (int from = 0; from < rows.size(); from += 1_000) {
            legacy.batchUpdate("INSERT INTO LEGACY." + table + " VALUES (" + marks + ")",
                    rows.subList(from, Math.min(rows.size(), from + 1_000)));
        }
    }

    private static BigDecimal monthlyPayment(BigDecimal principal, BigDecimal annualRate, int months) {
        double r = annualRate.doubleValue() / 1_200;
        double payment = principal.doubleValue() * r / (1 - Math.pow(1 + r, -months));
        return new BigDecimal(payment, MathContext.DECIMAL64).setScale(2, RoundingMode.HALF_UP);
    }

    /** About 3% of optional values are blank: half NULL, half an empty string the migration turns into NULL. */
    private static String blank(Random random, String value) {
        int roll = random.nextInt(200);
        return roll < 3 ? null : roll < 6 ? "" : value;
    }

    private static String borrowerId(int index) {
        return "B-" + (20_001 + index);
    }

    private static String date(LocalDate date) {
        return date.format(DATE);
    }
}
