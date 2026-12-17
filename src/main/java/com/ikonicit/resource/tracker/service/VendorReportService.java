package com.ikonicit.resource.tracker.service;

import com.ikonicit.resource.tracker.dto.VendorReportRequest;
import com.ikonicit.resource.tracker.dto.VendorReviewSummary;
import com.ikonicit.resource.tracker.exception.BadRequestException;
import com.ikonicit.resource.tracker.repository.VendorCandidateRepository;
import com.ikonicit.resource.tracker.repository.VendorCandidateRepository.VendorCandidateRow;
import com.ikonicit.resource.tracker.repository.VendorReviewRepository;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Builds the vendor Excel report: Summary + optional "All candidates" + one sheet per organization.
 * A vendor is an ORGANIZATION: letter case and extra spaces are ignored, so "madhav org" and
 * "madhav ORG" are one vendor. The people who submitted the candidates are listed as contacts.
 */
@Service
public class VendorReportService {

    private static final Logger log = LoggerFactory.getLogger(VendorReportService.class);

    private static final List<String> STATUSES =
            List.of("APPLIED", "SHORTLISTED", "INTERVIEW", "SELECTED", "REJECTED");
    private static final List<String> REVIEW_FILTERS = List.of("ALL", "REVIEWED", "NOT_REVIEWED");

    private static final String[] HEAD = {
            "Candidate name", "Candidate email", "Phone", "Location",
            "Opening", "Experience (yrs)", "Visa status", "Employment type",
            "Current salary", "Expected salary", "Notice period (days)",
            "Vendor name", "Vendor email",
            "Status", "Submitted on",
            "Review status", "Reviews sent", "Last review sent"};
    private static final int[] WIDTH = {24, 32, 16, 16, 52, 16, 16, 18, 16, 16, 20, 18, 32, 14, 16, 16, 14, 20};
    private static final int[][] SPANS = {{0, 3}, {4, 7}, {8, 10}, {11, 12}, {13, 14}, {15, 17}};
    private static final String[] SPAN_NAMES = {"Candidate", "Job", "Salary", "Vendor", "Pipeline", "Review"};

    private final VendorCandidateRepository vendorRepository;
    private final VendorReviewRepository reviewRepository;

    public VendorReportService(VendorCandidateRepository vendorRepository,
                               VendorReviewRepository reviewRepository) {
        this.vendorRepository = vendorRepository;
        this.reviewRepository = reviewRepository;
    }

    public record Report(String fileName, byte[] bytes) {
    }

    private record Line(VendorCandidateRow r, String status, VendorReviewSummary review) {
        boolean reviewed() {
            return review != null && review.reviewCount() != null && review.reviewCount() > 0;
        }
    }

    /** One organization with all its candidates and the people who submitted them. */
    private static final class Group {
        final String organization;  // display spelling (the newest candidate's)
        final String fallbackName;  // used only when there is no organization
        final Map<String, String> names = new LinkedHashMap<>();   // contact names, case-insensitive
        final Map<String, String> emails = new LinkedHashMap<>();  // contact emails, case-insensitive
        final List<Line> lines = new ArrayList<>();

        Group(VendorCandidateRow r) {
            this.organization = nz(r.getVendorOrganization()).strip();
            this.fallbackName = nz(r.getVendorName()).strip();
        }

        String label() {
            return organization.isBlank() ? fallbackName : organization;
        }

        void addContact(VendorCandidateRow r) {
            String n = nz(r.getVendorName()).strip();
            String e = nz(r.getVendorEmail()).strip();
            if (!n.isEmpty()) names.putIfAbsent(norm(n), n);
            if (!e.isEmpty()) emails.putIfAbsent(norm(e), e);
        }

        String contacts() {
            return String.join(", ", names.values());
        }

        String contactEmails() {
            return String.join(", ", emails.values());
        }
    }

    // ------------------------------------------------------------------ build

    @Transactional(readOnly = true)
    public Report build(VendorReportRequest req) {
        Set<String> wantedVendors = normalizeKeys(req == null ? null : req.vendors());
        Set<String> wantedStatuses = normalizeStatuses(req == null ? null : req.statuses());
        String review = req == null || req.review() == null || req.review().isBlank()
                ? "ALL" : req.review().strip().toUpperCase(Locale.ROOT);
        if (!REVIEW_FILTERS.contains(review)) {
            throw new BadRequestException("Invalid review filter.");
        }
        for (String s : wantedStatuses) {
            if (!STATUSES.contains(s)) throw new BadRequestException("Invalid status.");
        }
        boolean allSheet = req == null || req.includeAllSheet() == null || req.includeAllSheet();

        Map<Long, VendorReviewSummary> reviews = new HashMap<>();
        for (VendorReviewSummary s : reviewRepository.summarize()) reviews.put(s.vendorCandidateId(), s);

        // active candidates only, grouped per organization (same rule as the page)
        Map<String, Group> groups = new LinkedHashMap<>();
        for (VendorCandidateRow r : vendorRepository.findAllRows()) {
            String key = vendorKey(r);
            if (!wantedVendors.isEmpty() && !wantedVendors.contains(key)) continue;
            String status = nz(r.getApplicationStatus()).isBlank()
                    ? "APPLIED" : r.getApplicationStatus().strip().toUpperCase(Locale.ROOT);
            if (!wantedStatuses.isEmpty() && !wantedStatuses.contains(status)) continue;
            Line line = new Line(r, status, reviews.get(r.getId()));
            if ("REVIEWED".equals(review) && !line.reviewed()) continue;
            if ("NOT_REVIEWED".equals(review) && line.reviewed()) continue;
            Group group = groups.computeIfAbsent(key, k -> new Group(r));
            group.lines.add(line);
            group.addContact(r);
        }
        if (groups.isEmpty()) throw new BadRequestException("No candidates match this selection.");

        List<Group> list = new ArrayList<>(groups.values());
        list.sort(Comparator.comparing((Group g) -> g.label().toLowerCase(Locale.ROOT)));

        String name = "vendor-report-"
                + (wantedVendors.isEmpty() ? "all-vendors"
                : list.size() == 1 ? slug(list.get(0).label())
                : list.size() + "-vendors")
                + "-" + LocalDate.now() + ".xlsx";

        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Styles st = new Styles(wb);
            Set<String> used = new HashSet<>(List.of("summary", "all candidates"));
            String when = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm"));

            summarySheet(wb, st, list, wantedVendors.isEmpty(), wantedStatuses, review, when);
            if (allSheet) allCandidatesSheet(wb, st, list);
            for (Group g : list) vendorSheet(wb, st, g, sheetName(g.label(), used), when);

            wb.write(out);
            int total = list.stream().mapToInt(g -> g.lines.size()).sum();
            log.info("Vendor report built: {} organizations, {} candidates, review={}, statuses={}",
                    list.size(), total, review, wantedStatuses);
            return new Report(name, out.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException("Could not build the report", e);
        }
    }

    // ------------------------------------------------------------------ sheets

    private void summarySheet(Workbook wb, Styles st, List<Group> groups, boolean allVendors,
                              Set<String> statuses, String review, String when) {
        Sheet sh = wb.createSheet("Summary");
        put(sh.createRow(0), 0, "Vendor candidates report", st.title);
        String filters = "Vendors: " + (allVendors ? "all" : groups.size() + " selected")
                + "   |   Status: " + (statuses.isEmpty() ? "all" : String.join(", ", statuses))
                + "   |   Review: " + switch (review) {
            case "REVIEWED" -> "reviewed only";
            case "NOT_REVIEWED" -> "not reviewed only";
            default -> "all";
        };
        put(sh.createRow(1), 0, "Generated on " + when + "     " + filters, st.info);

        String[] head = {"Organization", "Contacts", "Contact emails", "Candidates", "Applied", "Shortlisted",
                "Interview", "Selected", "Rejected", "Reviewed", "Not reviewed", "Latest submission"};
        int[] width = {26, 28, 34, 12, 10, 12, 10, 10, 10, 10, 13, 18};
        Row h = sh.createRow(3);
        for (int c = 0; c < head.length; c++) {
            put(h, c, head[c], st.header);
            sh.setColumnWidth(c, width[c] * 256);
        }

        int r = 4;
        int[] total = new int[8]; // candidates, 5 statuses, reviewed, not reviewed
        LocalDateTime latestAll = null;
        for (Group g : groups) {
            Row row = sh.createRow(r++);
            put(row, 0, g.label(), st.text);
            put(row, 1, g.contacts(), st.text);
            put(row, 2, g.contactEmails(), st.text);
            int[] n = new int[8];
            LocalDateTime latest = null;
            for (Line l : g.lines) {
                n[0]++;
                int idx = STATUSES.indexOf(l.status());
                if (idx >= 0) n[1 + idx]++;
                if (l.reviewed()) n[6]++; else n[7]++;
                LocalDateTime d = l.r().getCreatedAt();
                if (d != null && (latest == null || d.isAfter(latest))) latest = d;
            }
            for (int i = 0; i < 8; i++) {
                put(row, 3 + i, n[i], st.integer);
                total[i] += n[i];
            }
            put(row, 11, latest, st.date);
            if (latest != null && (latestAll == null || latest.isAfter(latestAll))) latestAll = latest;
        }
        Row t = sh.createRow(r);
        put(t, 0, "Total", st.total);
        put(t, 1, "", st.total);
        put(t, 2, "", st.total);
        for (int i = 0; i < 8; i++) put(t, 3 + i, total[i], st.totalNum);
        put(t, 11, latestAll, st.totalDate);
        sh.createFreezePane(0, 4);
        printSetup(sh);
    }

    private void allCandidatesSheet(Workbook wb, Styles st, List<Group> groups) {
        Sheet sh = wb.createSheet("All candidates");
        List<Line> all = new ArrayList<>();
        for (Group g : groups) all.addAll(g.lines);
        writeTable(sh, 0, all, true, st);
        printSetup(sh);
    }

    private void vendorSheet(Workbook wb, Styles st, Group g, String sheetName, String when) {
        Sheet sh = wb.createSheet(sheetName);
        long reviewed = g.lines.stream().filter(Line::reviewed).count();
        put(sh.createRow(0), 0, "Organization: " + g.label(), st.title);
        put(sh.createRow(1), 0, "Contacts: " + g.contacts() + "     Emails: " + g.contactEmails(), st.info);
        put(sh.createRow(2), 0, "Generated on " + when + "     " + g.lines.size()
                + (g.lines.size() == 1 ? " candidate" : " candidates") + "  \u00B7  "
                + reviewed + " reviewed, " + (g.lines.size() - reviewed) + " not reviewed", st.info);
        writeTable(sh, 4, g.lines, false, st);
        printSetup(sh);
    }

    /** Group header row, column header row, then one row per candidate. Returns the next free row. */
    private int writeTable(Sheet sh, int top, List<Line> lines, boolean withOrg, Styles st) {
        int off = withOrg ? 1 : 0;
        Row g = sh.createRow(top);
        Row h = sh.createRow(top + 1);
        if (withOrg) {
            put(g, 0, "", st.group);
            put(h, 0, "Organization", st.header);
            sh.setColumnWidth(0, 26 * 256);
        }
        for (int i = 0; i < SPANS.length; i++) {
            int a = SPANS[i][0] + off, b = SPANS[i][1] + off;
            for (int c = a; c <= b; c++) put(g, c, c == a ? SPAN_NAMES[i] : "", st.group);
            sh.addMergedRegion(new CellRangeAddress(top, top, a, b));
        }
        for (int c = 0; c < HEAD.length; c++) {
            put(h, c + off, HEAD[c], st.header);
            sh.setColumnWidth(c + off, WIDTH[c] * 256);
        }

        int r = top + 2;
        for (Line l : lines) {
            VendorCandidateRow x = l.r();
            Row row = sh.createRow(r++);
            if (withOrg) put(row, 0, orgLabel(x), st.text);
            put(row, off, (nz(x.getFirstName()) + " " + nz(x.getLastName())).trim(), st.text);
            put(row, off + 1, x.getEmail(), st.text);
            put(row, off + 2, x.getPhone(), st.text);
            put(row, off + 3, x.getLocation(), st.text);
            put(row, off + 4, x.getOpeningName(), st.text);
            putInt(row, off + 5, x.getExperience(), st);
            put(row, off + 6, x.getVisaStatus(), st.text);
            put(row, off + 7, x.getEmploymentType(), st.text);
            putMoney(row, off + 8, x.getCurrentSalary(), x.getSalaryCurrency(), st);
            putMoney(row, off + 9, x.getExpectedSalary(), x.getSalaryCurrency(), st);
            putInt(row, off + 10, x.getNoticePeriod(), st);
            put(row, off + 11, x.getVendorName(), st.text);
            put(row, off + 12, x.getVendorEmail(), st.text);
            put(row, off + 13, l.status(), st.text);
            put(row, off + 14, x.getCreatedAt(), st.date);
            put(row, off + 15, l.reviewed() ? "Reviewed" : "Not reviewed", l.reviewed() ? st.reviewed : st.notReviewed);
            put(row, off + 16, l.reviewed() ? l.review().reviewCount().intValue() : 0, st.integer);
            put(row, off + 17, l.reviewed() ? l.review().lastSentAt() : null, st.dateTime);
        }
        sh.setAutoFilter(new CellRangeAddress(top + 1, Math.max(top + 1, r - 1), 0, HEAD.length - 1 + off));
        sh.createFreezePane(1 + off, top + 2);
        return r;
    }

    // ------------------------------------------------------------------ helpers

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** Lower-case, trimmed, inner whitespace collapsed: the comparison form of any text. */
    private static String norm(String s) {
        return nz(s).strip().toLowerCase(Locale.ROOT).replaceAll("(?U)\\s+", " ");
    }

    /** Vendor = organization. With no organization, the vendor name is used. Same rule as the page. */
    private static String vendorKey(VendorCandidateRow r) {
        String org = norm(r.getVendorOrganization());
        return org.isEmpty() ? "vendor:" + norm(r.getVendorName()) : org;
    }

    private static String orgLabel(VendorCandidateRow r) {
        String org = nz(r.getVendorOrganization()).strip();
        return org.isEmpty() ? nz(r.getVendorName()).strip() : org;
    }

    private static Set<String> normalizeKeys(List<String> in) {
        Set<String> out = new LinkedHashSet<>();
        if (in != null) {
            for (String s : in) {
                String k = norm(s);
                if (!k.isEmpty()) out.add(k);
            }
        }
        return out;
    }

    private static Set<String> normalizeStatuses(List<String> in) {
        Set<String> out = new LinkedHashSet<>();
        if (in != null) {
            for (String s : in) {
                if (s != null && !s.isBlank()) out.add(s.strip().toUpperCase(Locale.ROOT));
            }
        }
        return out;
    }

    private static String slug(String s) {
        String out = nz(s).replaceAll("[^A-Za-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return out.isEmpty() ? "vendor" : out;
    }

    /** Excel sheet names: max 31 chars, no \ / ? * [ ] : ' and unique (Excel ignores letter case). */
    private static String sheetName(String base, Set<String> used) {
        String n = nz(base).replaceAll("[\\\\/?*\\[\\]:']", " ").strip();
        if (n.isEmpty()) n = "Vendor";
        if (n.length() > 31) n = n.substring(0, 31).strip();
        String candidate = n;
        int i = 2;
        while (!used.add(candidate.toLowerCase(Locale.ROOT))) {
            String suffix = " (" + i++ + ")";
            candidate = n.substring(0, Math.min(n.length(), 31 - suffix.length())) + suffix;
        }
        return candidate;
    }

    private static void printSetup(Sheet sh) {
        sh.setFitToPage(true);
        PrintSetup ps = sh.getPrintSetup();
        ps.setLandscape(true);
        ps.setFitWidth((short) 1);
        ps.setFitHeight((short) 0);
    }

    private static Double amount(String raw) {
        if (raw == null) return null;
        String digits = raw.replaceAll("[^0-9.]", "");
        if (digits.isEmpty()) return null;
        try {
            double v = Double.parseDouble(digits);
            return v > 0 ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void put(Row row, int col, String v, CellStyle cs) {
        Cell c = row.createCell(col);
        c.setCellValue(v == null ? "" : v);
        c.setCellStyle(cs);
    }

    private static void put(Row row, int col, int v, CellStyle cs) {
        Cell c = row.createCell(col);
        c.setCellValue(v);
        c.setCellStyle(cs);
    }

    private static void put(Row row, int col, LocalDateTime v, CellStyle cs) {
        Cell c = row.createCell(col);
        if (v != null) c.setCellValue(v);
        c.setCellStyle(cs);
    }

    private static void putInt(Row row, int col, Integer v, Styles st) {
        Cell c = row.createCell(col);
        if (v != null) c.setCellValue(v);
        c.setCellStyle(st.integer);
    }

    private static void putMoney(Row row, int col, String raw, String currency, Styles st) {
        Cell c = row.createCell(col);
        Double v = amount(raw);
        if (v != null) c.setCellValue(v);
        c.setCellStyle(st.salary(currency));
    }

    // ------------------------------------------------------------------ styles

    private static final class Styles {
        final CellStyle title, info, header, group, text, integer, date, dateTime,
                total, totalNum, totalDate, reviewed, notReviewed;
        private final Workbook wb;
        private final DataFormat df;
        private final Map<String, CellStyle> salary = new HashMap<>();

        Styles(Workbook wb) {
            this.wb = wb;
            this.df = wb.createDataFormat();
            Font big = font(true, (short) 14, null);
            Font bold = font(true, (short) 11, null);
            Font white = font(true, (short) 11, IndexedColors.WHITE);
            Font green = font(true, (short) 11, IndexedColors.GREEN);
            Font grey = font(false, (short) 11, IndexedColors.GREY_50_PERCENT);

            title = make(big, null, false, false, null);
            info = make(font(false, (short) 10, IndexedColors.GREY_50_PERCENT), null, false, false, null);
            header = make(white, IndexedColors.DARK_BLUE, true, true, null);
            group = make(bold, IndexedColors.LIGHT_CORNFLOWER_BLUE, true, true, null);
            text = make(null, null, true, false, null);
            integer = make(null, null, true, false, "0");
            date = make(null, null, true, false, "dd mmm yyyy");
            dateTime = make(null, null, true, false, "dd mmm yyyy hh:mm");
            total = make(bold, IndexedColors.GREY_25_PERCENT, true, false, null);
            totalNum = make(bold, IndexedColors.GREY_25_PERCENT, true, false, "0");
            totalDate = make(bold, IndexedColors.GREY_25_PERCENT, true, false, "dd mmm yyyy");
            reviewed = make(green, null, true, false, null);
            notReviewed = make(grey, null, true, false, null);
        }

        private Font font(boolean bold, short size, IndexedColors color) {
            Font f = wb.createFont();
            f.setBold(bold);
            f.setFontHeightInPoints(size);
            if (color != null) f.setColor(color.getIndex());
            return f;
        }

        private CellStyle make(Font f, IndexedColors fill, boolean border, boolean center, String format) {
            CellStyle cs = wb.createCellStyle();
            if (f != null) cs.setFont(f);
            if (fill != null) {
                cs.setFillForegroundColor(fill.getIndex());
                cs.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            }
            if (border) {
                cs.setBorderTop(BorderStyle.THIN);
                cs.setBorderBottom(BorderStyle.THIN);
                cs.setBorderLeft(BorderStyle.THIN);
                cs.setBorderRight(BorderStyle.THIN);
            }
            if (center) {
                cs.setAlignment(HorizontalAlignment.CENTER);
                cs.setVerticalAlignment(VerticalAlignment.CENTER);
            }
            if (format != null) cs.setDataFormat(df.getFormat(format));
            return cs;
        }

        /** Number with the vendor's currency symbol; rupees use lakh/crore grouping. */
        CellStyle salary(String symbol) {
            String s = (symbol == null || symbol.isBlank() ? "\u20B9" : symbol.trim()).replace("\"", "");
            return salary.computeIfAbsent(s, k -> make(null, null, true, false,
                    "\u20B9".equals(k)
                            ? "[>=10000000]\"\u20B9\"##\\,##\\,##\\,##0;[>=100000]\"\u20B9\"##\\,##\\,##0;\"\u20B9\"##,##0"
                            : "\"" + k + "\"#,##0"));
        }
    }
}