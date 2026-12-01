package jdbc;

import com.zaxxer.hikari.HikariDataSource;

import java.math.BigDecimal;
import java.sql.*;

public class JdbcLabApp {

    public static void main(String[] args) {
        try (HikariDataSource pool = DbConfig.createPool()) {
            System.out.println("=== 1. CRUD (PreparedStatement) ===");
            int newId = createAccount(pool, "Богдан", new BigDecimal("1500.00"));
            readAllAccounts(pool);
            updateBalance(pool, newId, new BigDecimal("2000.00"));
            deleteAccount(pool, newId);

            System.out.println("\n=== 2. Транзакція (переказ коштів) ===");
            transferMoney(pool, 1, 2, new BigDecimal("250.00"));
            readAllAccounts(pool);

            System.out.println("\n=== 3. Обробка помилок (відкат транзакції) ===");
            // Спроба списати більше, ніж є на балансі (спрацює CHECK Balance >= 0)
            transferMoney(pool, 1, 2, new BigDecimal("99999.00"));

            System.out.println("\n=== 4. Порівняння швидкодії (100 запитів) ===");
            int iterations = 100;
            long withoutPoolMs = benchmarkWithoutPool(iterations);
            long withPoolMs = benchmarkWithPool(pool, iterations);

            System.out.printf("Без пулу (DriverManager): %d мс%n", withoutPoolMs);
            System.out.printf("З пулом (HikariCP):       %d мс%n", withPoolMs);
            System.out.printf("Прискорення:              %.2fx%n", (double) withoutPoolMs / Math.max(1, withPoolMs));

        } catch (SQLException e) {
            System.err.println("Критична помилка БД: " + e.getMessage());
        }
    }

    // CREATE
    private static int createAccount(HikariDataSource pool, String owner, BigDecimal balance) throws SQLException {
        String sql = "INSERT INTO Accounts (OwnerName, Balance) VALUES (?, ?)";
        try (Connection conn = pool.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, owner);
            ps.setBigDecimal(2, balance);
            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    int id = keys.getInt(1);
                    System.out.println("Створено рахунок ID=" + id);
                    return id;
                }
            }
        }
        throw new SQLException("Не вдалося отримати ID створеного запису.");
    }

    // READ
    private static void readAllAccounts(HikariDataSource pool) throws SQLException {
        String sql = "SELECT Id, OwnerName, Balance FROM Accounts";
        try (Connection conn = pool.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                System.out.printf("ID=%d | %s | %.2f грн%n",
                        rs.getInt("Id"), rs.getString("OwnerName"), rs.getBigDecimal("Balance"));
            }
        }
    }

    // UPDATE
    private static void updateBalance(HikariDataSource pool, int id, BigDecimal newBalance) throws SQLException {
        String sql = "UPDATE Accounts SET Balance = ? WHERE Id = ?";
        try (Connection conn = pool.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, newBalance);
            ps.setInt(2, id);
            int rows = ps.executeUpdate();
            System.out.println("Оновлено рядків: " + rows);
        }
    }

    // DELETE
    private static void deleteAccount(HikariDataSource pool, int id) throws SQLException {
        String sql = "DELETE FROM Accounts WHERE Id = ?";
        try (Connection conn = pool.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            int rows = ps.executeUpdate();
            System.out.println("Видалено рядків: " + rows);
        }
    }

    // Транзакція з 2 кроками: списання та зарахування
    private static void transferMoney(HikariDataSource pool, int fromId, int toId, BigDecimal amount) {
        String withdrawSql = "UPDATE Accounts SET Balance = Balance - ? WHERE Id = ?";
        String depositSql = "UPDATE Accounts SET Balance = Balance + ? WHERE Id = ?";

        try (Connection conn = pool.getConnection()) {
            conn.setAutoCommit(false); // Початок транзакції
            try (PreparedStatement withdraw = conn.prepareStatement(withdrawSql);
                 PreparedStatement deposit = conn.prepareStatement(depositSql)) {

                withdraw.setBigDecimal(1, amount);
                withdraw.setInt(2, fromId);
                withdraw.executeUpdate();

                deposit.setBigDecimal(1, amount);
                deposit.setInt(2, toId);
                deposit.executeUpdate();

                conn.commit();
                System.out.printf("Переказ %.2f грн (ID %d -> ID %d) успішний.%n", amount, fromId, toId);
            } catch (SQLException e) {
                conn.rollback(); // Відкат при будь-якій помилці
                System.err.printf("Помилка транзакції (виконано ROLLBACK): %s (SQLState=%s)%n",
                        e.getMessage(), e.getSQLState());
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            System.err.println("Помилка підключення: " + e.getMessage());
        }
    }

    // Бенчмарк без пулу (щоразу відкривається нове TCP-з'єднання)
    private static long benchmarkWithoutPool(int iterations) throws SQLException {
        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            try (Connection conn = DbConfig.getDirectConnection();
                 PreparedStatement ps = conn.prepareStatement("SELECT 1");
                 ResultSet rs = ps.executeQuery()) {
                rs.next();
            }
        }
        return (System.nanoTime() - start) / 1_000_000;
    }

    // Бенчмарк з HikariCP (з'єднання беруться з пулу і повертаються назад)
    private static long benchmarkWithPool(HikariDataSource pool, int iterations) throws SQLException {
        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            try (Connection conn = pool.getConnection();
                 PreparedStatement ps = conn.prepareStatement("SELECT 1");
                 ResultSet rs = ps.executeQuery()) {
                rs.next();
            }
        }
        return (System.nanoTime() - start) / 1_000_000;
    }
}