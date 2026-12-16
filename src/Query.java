package capture;

import java.util.*;
import java.util.regex.*;
import java.nio.file.*;
import java.io.IOException;
import org.jkiss.dbeaver.model.sql.*;
import net.sf.jsqlparser.statement.select.Select;

record Query(int number, String sql, String display, int offset, String label) {
    private static final Pattern COMMENT = Pattern.compile("(?s)^\\s*(?:--\\s*([^\\r\\n]+)|/\\*(?!\\+)(.*?)\\*/)");
    // Conservative second check for modifying CTEs, SELECT INTO and locking reads.
    private static final Pattern UNSAFE = Pattern.compile("(?i)\\b(insert|update|delete|merge|into|execute|call|drop|alter|truncate|create|nextval|lock|outfile|dumpfile)\\b|\\bnext\\s+value\\s+for\\b");
    // Early 25.x has no SQLQuery.hasVariableKeyword(). Keep the native check when available.
    private static boolean hasVariables(SQLQuery query) {
        if (query.getText().contains("${")) return true;
        try {
            return (boolean) SQLQuery.class.getMethod("hasVariableKeyword").invoke(query);
        } catch (NoSuchMethodException olderVersion) {
            return false; // Bound parameters are checked separately on all versions.
        } catch (ReflectiveOperationException failure) {
            return true;
        }
    }
    static Query from(SQLQuery q, int number, String doc) {
        String sql = q.getText();
        if (!(q.getStatement() instanceof Select) || q.isModifying() || q.isMutatingStatement()
                || hasVariables(q) || (q.getParameters()!=null && !q.getParameters().isEmpty())
                || UNSAFE.matcher(sql).find()) return null;
        int start = q.getOffset(), end = Math.min(doc.length(), start + q.getLength());
        if (end < doc.length() && doc.charAt(end)==';') end++;
        String display = doc.substring(start, end).stripTrailing();
        var m = COMMENT.matcher(display);
        String name = "Query";
        if (m.find()) name = Objects.requireNonNullElse(m.group(1),m.group(2)).strip();
        else {
            if (q.getStatement() instanceof net.sf.jsqlparser.statement.select.PlainSelect select
                    && select.getWithItemsList()==null && select.getJoins()==null
                    && select.getFromItem() instanceof net.sf.jsqlparser.schema.Table table) name=table.getName();
        }
        return new Query(number, sql, display, start, clean(name));
    }
    static String clean(String s) {
        s = s.replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]+","_").replaceAll("\\s+"," ").strip();
        return s.isEmpty() ? "Query" : s.substring(0,s.offsetByCodePoints(0,Math.min(64,s.codePointCount(0,s.length()))));
    }
    Path save(Path dir, byte[] png, boolean error) throws IOException {
        String base = "%03d_%s%s".formatted(number,label,error?"_ERROR":"");
        for (int i=1;;i++) {
            Path dest = dir.resolve(base + (i==1?"":"_"+i) + ".png");
            try { return Files.write(dest,png,StandardOpenOption.CREATE_NEW); }
            catch (FileAlreadyExistsException ignored) { }
        }
    }
}
