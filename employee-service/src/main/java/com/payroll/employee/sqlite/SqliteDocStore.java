package com.payroll.employee.sqlite;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.payroll.employee.ChangeRequest;
import com.payroll.employee.Employee;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.DirectFieldAccessor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

public class SqliteDocStore {

    abstract static class EmployeeMixin {
        @JsonIgnore(false) @JsonProperty private String bankAccountEncrypted;
        @JsonProperty(access = JsonProperty.Access.AUTO) private String bankAccountNumber;
        @JsonProperty(access = JsonProperty.Access.AUTO) private String bankAccountLast4;
        @JsonProperty(access = JsonProperty.Access.AUTO) private Instant bankUpdatedAt;
        @JsonProperty(access = JsonProperty.Access.AUTO) private List<Employee.SalaryRevision> salaryHistory;
    }

    abstract static class ChangeRequestMixin {
        @JsonIgnore(false) @JsonProperty public String bankAccountEncrypted;
    }

    private final String url;
    private final ObjectMapper mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .addMixIn(Employee.class, EmployeeMixin.class)
            .addMixIn(ChangeRequest.class, ChangeRequestMixin.class);

    public SqliteDocStore(String path) {
        try {
            Path p = Path.of(path).toAbsolutePath();
            if (p.getParent() != null) {
                Files.createDirectories(p.getParent());
            }
            this.url = "jdbc:sqlite:" + p + "?busy_timeout=30000";
            try (Connection c = DriverManager.getConnection(url); Statement st = c.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS docs (coll TEXT NOT NULL, id TEXT NOT NULL, code TEXT, json TEXT NOT NULL, PRIMARY KEY (coll, id))");
                st.execute("CREATE INDEX IF NOT EXISTS idx_docs_code ON docs (coll, code)");
            }
        } catch (Exception e) {
            throw new IllegalStateException("cannot open SQLite file " + path, e);
        }
    }

    @SuppressWarnings("unchecked")
    public <R> R repository(Class<R> repositoryInterface, Class<?> entityType, String collection) {
        InvocationHandler handler = (proxy, method, args) -> {
            Object[] a = args == null ? new Object[0] : args;
            return switch (method.getName()) {
                case "save" -> save(collection, entityType, a[0]);
                case "findById" -> Optional.ofNullable(find(collection, entityType, "id", (String) a[0]).stream().findFirst().orElse(null));
                case "count" -> (long) all(collection, entityType).size();
                case "findAll" -> findAll(collection, entityType, a);
                case "findByEmployeeCode" -> a.length == 1
                        ? Optional.ofNullable(find(collection, entityType, "code", (String) a[0]).stream().findFirst().orElse(null))
                        : page(filter(all(collection, entityType), "employeeCode", a[0]), (Pageable) a[1]);
                case "findByActiveTrue" -> filterBool(all(collection, entityType), false);
                case "findByActiveTrueAndBankAccountEncryptedNotNull" -> filterBool(all(collection, entityType), true);
                case "findByStatusOrderByRequestedAtDesc" ->
                        sorted(filter(all(collection, entityType), "status", a[0]), Sort.by(Sort.Direction.DESC, "requestedAt"));
                case "findAllByOrderByRequestedAtDesc" ->
                        sorted(all(collection, entityType), Sort.by(Sort.Direction.DESC, "requestedAt"));
                case "toString" -> "SqliteRepository[" + collection + "]";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == a[0];
                default -> throw new UnsupportedOperationException(
                        "SQLite test store does not implement " + repositoryInterface.getSimpleName() + "." + method.getName());
            };
        };
        return (R) Proxy.newProxyInstance(repositoryInterface.getClassLoader(), new Class<?>[]{repositoryInterface}, handler);
    }

    private synchronized Object save(String coll, Class<?> type, Object entity) throws Exception {
        DirectFieldAccessor f = new DirectFieldAccessor(entity);
        if (f.getPropertyValue("id") == null) {
            f.setPropertyValue("id", UUID.randomUUID().toString());
        }
        String id = (String) f.getPropertyValue("id");
        Object codeValue = f.isReadableProperty("employeeCode") ? f.getPropertyValue("employeeCode") : null;
        String code = codeValue == null ? null : codeValue.toString();
        if (code != null && "employees".equals(coll)) {
            for (Object other : find(coll, type, "code", code)) {
                if (!id.equals(new DirectFieldAccessor(other).getPropertyValue("id"))) {
                    throw new DuplicateKeyException("employeeCode already exists: " + code);
                }
            }
        }
        try (Connection c = DriverManager.getConnection(url);
             PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO docs(coll, id, code, json) VALUES (?,?,?,?)")) {
            ps.setString(1, coll);
            ps.setString(2, id);
            ps.setString(3, code);
            ps.setString(4, mapper.writeValueAsString(entity));
            ps.executeUpdate();
        }
        return entity;
    }

    private synchronized List<Object> find(String coll, Class<?> type, String column, String value) throws Exception {
        List<Object> out = new ArrayList<>();
        try (Connection c = DriverManager.getConnection(url);
             PreparedStatement ps = c.prepareStatement("SELECT json FROM docs WHERE coll = ? AND " + column + " = ?")) {
            ps.setString(1, coll);
            ps.setString(2, value);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(mapper.readValue(rs.getString(1), type));
                }
            }
        }
        return out;
    }

    private synchronized List<Object> all(String coll, Class<?> type) throws Exception {
        List<Object> out = new ArrayList<>();
        try (Connection c = DriverManager.getConnection(url);
             PreparedStatement ps = c.prepareStatement("SELECT json FROM docs WHERE coll = ?")) {
            ps.setString(1, coll);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(mapper.readValue(rs.getString(1), type));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    private Object findAll(String coll, Class<?> type, Object[] a) throws Exception {
        List<Object> list = all(coll, type);
        if (a.length == 0) {
            return list;
        }
        if (a[0] instanceof Sort sort) {
            return sorted(list, sort);
        }
        Pageable p = (Pageable) a[0];
        List<Object> sorted = sorted(list, p.getSort());
        int from = (int) Math.min(p.getOffset(), sorted.size());
        int to = Math.min(from + p.getPageSize(), sorted.size());
        return new PageImpl<>(sorted.subList(from, to), p, sorted.size());
    }

    private List<Object> page(List<Object> list, Pageable p) {
        List<Object> sorted = sorted(list, p.getSort());
        int from = (int) Math.min(p.getOffset(), sorted.size());
        return new ArrayList<>(sorted.subList(from, Math.min(from + p.getPageSize(), sorted.size())));
    }

    private static Object value(Object o, String property) {
        return new DirectFieldAccessor(o).getPropertyValue(property);
    }

    private static List<Object> filter(List<Object> list, String property, Object expected) {
        return list.stream().filter(o -> expected != null && expected.equals(value(o, property))).toList();
    }

    private static List<Object> filterBool(List<Object> list, boolean requireBank) {
        return list.stream()
                .filter(o -> Boolean.TRUE.equals(value(o, "active")))
                .filter(o -> !requireBank || value(o, "bankAccountEncrypted") != null)
                .toList();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<Object> sorted(List<Object> list, Sort sort) {
        List<Object> out = new ArrayList<>(list);
        if (sort == null || sort.isUnsorted()) {
            return out;
        }
        Comparator<Object> cmp = null;
        for (Sort.Order order : sort) {
            Comparator<Object> c = Comparator.comparing(o -> (Comparable) value(o, order.getProperty()),
                    Comparator.nullsFirst(Comparator.naturalOrder()));
            c = order.isDescending() ? c.reversed() : c;
            cmp = cmp == null ? c : cmp.thenComparing(c);
        }
        out.sort(cmp);
        return out;
    }
}
