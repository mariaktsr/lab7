package server.handler.command.complex;

import common.model.HumanBeing;
import common.model.User;
import common.request.Request;
import common.response.Response;
import server.db.DatabaseManager;
import server.handler.CollectionManager;
import server.handler.CollectionManagerProxy;
import server.handler.ICollectionManager;
import server.handler.command.Command;

//Команда обновления элемента по ID

public class UpdateCommand implements Command {

    private final ICollectionManager manager;
    private final DatabaseManager dbManager;

    public UpdateCommand(ICollectionManager manager, DatabaseManager dbManager) {
        this.manager = manager;
        this.dbManager = dbManager;
    }

    @Override
    public Response execute(Request request) {
        String[] args = request.getArguments();
        HumanBeing updatedHuman = request.getData(HumanBeing.class);
        User user = request.getUser();

        if (args == null || args.length == 0) {
            return Response.error("Команда update требует ID элемента!");
        }
        if (updatedHuman == null) {
            return Response.error("Внутренняя ошибка: объект HumanBeing не передан");
        }
        if (user == null) {
            return Response.error("Пользователь не аутентифицирован");
        }

        Long id;
        try {
            id = Long.parseLong(args[0].trim());
        } catch (NumberFormatException e) {
            return Response.error("ID должен быть числом!");
        }

        try {
            //находим существующий элемент в памяти (чтобы узнать старого владельца)
            //для поиска используем реальный менеджер, чтобы убедиться, что объект вообще существует в системе
            HumanBeing existing = manager.getCollection().stream()
                    .filter(h -> h.getId().equals(id))
                    .findFirst()
                    .orElse(null);

            if (existing == null) {
                return Response.error("Элемент с ID=" + id + " не найден!");
            }

            //подготовка объекта к обновлению (сохраняем системные поля)
            updatedHuman.setId(id);
            updatedHuman.setCreationDate(existing.getCreationDate());
            updatedHuman.setOwner(existing.getOwner());

            //обновление в БД
            boolean success = dbManager.update(updatedHuman);

            //обновление в памяти через ПРОКСИ
            if (success) {

                CollectionManager realManager = (CollectionManager) manager;
                CollectionManagerProxy proxy = new CollectionManagerProxy(realManager, user.getLogin());

                proxy.update(id, updatedHuman);
                return Response.success("Элемент с ID=" + id + " успешно обновлён");
            } else {
                return Response.error("Ошибка обновления элемента в базе данных");
            }
        } catch (SecurityException e) {
            return Response.error(e.getMessage());
        } catch (Exception e) {
            return Response.error("Ошибка выполнения команды: " + e.getMessage());
        }
    }

    @Override
    public String getDescription() {
        return "обновить значение элемента коллекции, id которого равен заданному";
    }
}