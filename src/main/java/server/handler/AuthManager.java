package server.handler;

import common.model.User;
import common.util.PasswordHasher;
import server.db.DatabaseManager;

//Менеджер аутентификации
//отвечает за регистрацию новых пользователей, проверку учетных данных


 public class AuthManager {

    private final DatabaseManager dbManager;

    public AuthManager(DatabaseManager dbManager) {
        if (dbManager == null) {
            throw new IllegalArgumentException("DatabaseManager не может быть null");
        }
        this.dbManager = dbManager;
    }

    //Регистрирует нового пользователя в БД
    public boolean register(String login, String rawPassword) {
        if (login == null || login.trim().isEmpty() || rawPassword == null || rawPassword.isEmpty()) {
            return false;
        }
        String hash = PasswordHasher.hash(rawPassword.trim());
        return dbManager.register(login.trim(), hash);
    }

    //Аутентифицирует пользователя
    public User authenticate(String login, String rawPassword) {
        if (login == null || rawPassword == null) {
            return null;
        }
        String hash = PasswordHasher.hash(rawPassword.trim());
        String authenticatedLogin = dbManager.authenticate(login.trim(), hash);

        if (authenticatedLogin != null) {
            return new User(authenticatedLogin, hash);
        }
        return null;
    }

    //Проверяет, является ли пользователь в запросе авторизованным
    //(логин и пароль отправляются с каждым запросом)
    //метод сверяет их с БД для подтверждения доступа
    public boolean verifyUser(User user) {
        if (user == null) {
            return false;
        }
        return dbManager.authenticate(user.getLogin(), user.getPasswordHash()) != null;
    }
}