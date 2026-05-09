package server.db;

import common.model.*;

import java.sql.*;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

//Менеджер работы с реляционной СУБД PostgreSQL

public class DatabaseManager {

    private final String url;
    private final Properties props;

    public DatabaseManager(String host, String dbName, String user, String password) {
        this.url = "jdbc:postgresql://" + host + ":5432/" + dbName;
        this.props = new Properties();
        this.props.setProperty("user", user);
        this.props.setProperty("password", password);
    }

    //Инициализирует схему БД: таблицы и последовательности
    public void init() throws SQLException {
        try (Connection conn = DriverManager.getConnection(url, props)) {
            conn.setAutoCommit(false);
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS users (
                        login VARCHAR(255) PRIMARY KEY,
                        password_hash VARCHAR(100) NOT NULL
                    )
                    """);
                stmt.execute("""
                    CREATE SEQUENCE IF NOT EXISTS human_beings_id_seq
                    START WITH 1 INCREMENT BY 1
                    """);
                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS human_beings (
                        id BIGINT PRIMARY KEY DEFAULT nextval('human_beings_id_seq'),
                        name VARCHAR(255) NOT NULL,
                        x DOUBLE PRECISION NOT NULL,
                        y BIGINT NOT NULL CHECK (y > -228),
                        creation_date TIMESTAMP WITH TIME ZONE NOT NULL,
                        real_hero BOOLEAN NOT NULL,
                        has_toothpick BOOLEAN NOT NULL,
                        impact_speed BIGINT NOT NULL CHECK (impact_speed > -428),
                        weapon_type VARCHAR(50) NOT NULL,
                        mood VARCHAR(50) NOT NULL,
                        car_name VARCHAR(255),
                        owner_login VARCHAR(255) NOT NULL REFERENCES users(login)
                    )
                    """);
                conn.commit();
                System.out.println("База данных инициализирована успешно.");
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    public boolean register(String login, String passwordHash) {
        String sql = "INSERT INTO users (login, password_hash) VALUES (?, ?)";
        try (Connection conn = DriverManager.getConnection(url, props);
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, login);
            stmt.setString(2, passwordHash);
            stmt.executeUpdate();
            return true;
        } catch (SQLException e) {
            return false; //23505 unique_violation
        }
    }

    public String authenticate(String login, String passwordHash) {
        String sql = "SELECT password_hash FROM users WHERE login = ?";
        try (Connection conn = DriverManager.getConnection(url, props);
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, login);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    String storedHash = rs.getString("password_hash");
                    if (storedHash.equals(passwordHash)) {
                        return login;
                    }
                }
            }
        } catch (SQLException e) {
            System.err.println("Ошибка запроса к БД при аутентификации: " + e.getMessage());
        }
        return null;
    }

    public List<HumanBeing> loadAll() throws SQLException {
        List<HumanBeing> result = new ArrayList<>();
        String sql = "SELECT * FROM human_beings ORDER BY id";
        try (Connection conn = DriverManager.getConnection(url, props);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                result.add(mapRowToHumanBeing(rs));
            }
        }
        return result;
    }

    public boolean save(HumanBeing human) throws SQLException {
        String sql = """
            INSERT INTO human_beings (id, name, x, y, creation_date, real_hero, has_toothpick,
                                      impact_speed, weapon_type, mood, car_name, owner_login)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;
        try (Connection conn = DriverManager.getConnection(url, props);
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            bindHumanToStatement(stmt, human, true);
            return stmt.executeUpdate() > 0;
        }
    }

    public boolean update(HumanBeing human) throws SQLException {
        String sql = """
            UPDATE human_beings 
            SET name=?, x=?, y=?, creation_date=?, real_hero=?, has_toothpick=?, 
                impact_speed=?, weapon_type=?, mood=?, car_name=?, owner_login=? 
            WHERE id=?
            """;
        try (Connection conn = DriverManager.getConnection(url, props);
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            bindHumanToStatement(stmt, human, false);
            stmt.setLong(12, human.getId()); //12-й параметр - ID в WHERE
            return stmt.executeUpdate() > 0;
        }
    }

    public boolean deleteById(Long id) throws SQLException {
        String sql = "DELETE FROM human_beings WHERE id = ?";
        try (Connection conn = DriverManager.getConnection(url, props);
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, id);
            return stmt.executeUpdate() > 0;
        }
    }

    //Полная синхронизация коллекции из памяти в БД (для команды save из серверной консоли)
    //Использует транзакцию: либо все данные сохраняются, либо ни одного
    public void saveAllToDatabase(List<HumanBeing> collection) throws SQLException {
        try (Connection conn = DriverManager.getConnection(url, props)) {
            conn.setAutoCommit(false);
            try {
                //Очистка таблицы
                try (Statement clearStmt = conn.createStatement()) {
                    clearStmt.execute("DELETE FROM human_beings");
                }

                //Пакетная вставка
                String insertSql = """
                    INSERT INTO human_beings (id, name, x, y, creation_date, real_hero, has_toothpick,
                                              impact_speed, weapon_type, mood, car_name, owner_login)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """;
                try (PreparedStatement pstmt = conn.prepareStatement(insertSql)) {
                    for (HumanBeing h : collection) {
                        bindHumanToStatement(pstmt, h, true);
                        pstmt.addBatch();
                    }
                    pstmt.executeBatch();
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    public long getNextIdFromSequence() throws SQLException {
        String sql = "SELECT nextval('human_beings_id_seq')";
        try (Connection conn = DriverManager.getConnection(url, props);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            if (rs.next()) {
                return rs.getLong(1);
            }
            throw new SQLException("Не удалось получить следующий ID из последовательности");
        }
    }

    //HumanBeing в PreparedStatement
    private void bindHumanToStatement(PreparedStatement stmt, HumanBeing human, boolean includeId) throws SQLException {
        if (includeId) stmt.setLong(1, human.getId());
        int idx = includeId ? 2 : 1;

        stmt.setString(idx++, human.getName());
        stmt.setDouble(idx++, human.getCoordinates().getX());
        stmt.setLong(idx++, human.getCoordinates().getY());
        stmt.setObject(idx++, Timestamp.valueOf(human.getCreationDate().toLocalDateTime()));
        stmt.setBoolean(idx++, human.getRealHero());
        stmt.setBoolean(idx++, human.isHasToothpick());
        stmt.setLong(idx++, human.getImpactSpeed());
        stmt.setString(idx++, human.getWeaponType().name());
        stmt.setString(idx++, human.getMood().name());
        stmt.setString(idx++, human.getCar() != null ? human.getCar().getName() : null);
        stmt.setString(idx, human.getOwner().getLogin());
    }

    private HumanBeing mapRowToHumanBeing(ResultSet rs) throws SQLException {
        Long id = rs.getLong("id");
        String name = rs.getString("name");
        double x = rs.getDouble("x");
        Long y = rs.getLong("y");
        Timestamp ts = rs.getTimestamp("creation_date");
        ZonedDateTime creationDate = ts.toLocalDateTime().atZone(java.time.ZoneId.systemDefault());

        Boolean realHero = rs.getBoolean("real_hero");
        boolean hasToothpick = rs.getBoolean("has_toothpick");
        Long impactSpeed = rs.getLong("impact_speed");
        WeaponType weaponType = WeaponType.valueOf(rs.getString("weapon_type"));
        Mood mood = Mood.valueOf(rs.getString("mood"));

        String carName = rs.getString("car_name");
        Car car = (carName != null && !carName.isEmpty()) ? new Car(carName) : null;

        String ownerLogin = rs.getString("owner_login");
        User owner = new User(ownerLogin, "db_loaded_placeholder");

        return new HumanBeing(id, name, new Coordinates(x, y), creationDate,
                realHero, hasToothpick, impactSpeed, weaponType, mood, car, owner);
    }
}