# Spring Boot

`ruslo-spring-boot-starter` строит движок из `DataSource` и transaction manager приложения. Настройки `ruslo.*` ему
не нужны: при запуске он создаёт таблицы движка, транзакционный worker `DEFAULT` и запускает диспетчер. Настройки на
случай, когда значения по умолчанию не подходят.

```xml
<dependency>
    <groupId>io.github.neherim</groupId>
    <artifactId>ruslo-spring-boot-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

Стартер регистрирует `ProcessEngine` под именем `rusloProcessEngine`, а `ProcessEngineAdmin` — под именем
`rusloProcessEngineAdmin`. Внедряйте их по типу. Ruslo добавляет префикс `ruslo` к именам бинов, которые
задаёт в своих Spring-модулях.

При обновлении с версии, в которой имена бинов были без префикса, обновите явные ссылки, например в
`@Qualifier` и `@Resource`. Для замены бина рабочего по умолчанию по имени используйте `rusloDefaultWorker`.

Чтобы задать свой источник времени для движка, объявите бин `RusloTimeSource` с любым именем. Стартер выбирает
его по типу. Если в приложении уже есть `Clock`, его можно использовать как источник.

```java
@Bean
RusloTimeSource processTime(Clock applicationClock) {
    return applicationClock::instant;
}
```

## Definitions

Каждый бин `ProcessDefinition` регистрируется в движке при запуске. Наследуйте `SpringProcessDefinition`, чтобы брать
шаги и обработчики из контекста через `bean(Type.class)`:

```java
@Component
public class OrderProcessDefinition extends SpringProcessDefinition {
    @Override
    public ProcessSpec define(ProcessSpecBuilder builder) {
        return builder.type(TYPE)
            .initialState(CREATED)
            .step(CREATED, bean(CreateOrderStep.class), WAITING_FOR_PAYMENT)
            // ...
            .build();
    }
}
```

`define` вызывается после создания всех singleton-бинов, поэтому `bean(...)` не вызывает ранней инициализации и
циклических зависимостей. Внедрение бинов обработчиков через конструктор в `ProcessDefinition` тоже работает.

## Свойства

Свойства начинаются с `ruslo.*`; полный список — в [configuration.md](configuration.md#настройки).
Неизвестные свойства `ruslo.*` ломают запуск, поэтому опечатка не игнорируется молча.
Workers объявляются свойствами `ruslo.workers.*` или бинами `WorkerSpec`: [workers.md](workers.md#регистрация).

## Транзакции приложения

Операции движка присоединяются к активной транзакции приложения (`PROPAGATION_REQUIRED`). Запуск процесса,
постановка сообщения в очередь через `sendMessage` и обработка через `handleMessage` атомарны с изменениями
приложения на том же `DataSource` и transaction manager. При откате отменяются все эти изменения. Диспетчер
выполняет шаги процесса после коммита, каждый в своей транзакции.

Ошибка движка (ошибка базы данных, `ProcessNotFoundException`, необъявленный тип сообщения) бросается внутри
транзакции и, как обычно в Spring, помечает её rollback-only, даже если её перехватили.

`sendMessage`, `handleMessage` и `resumeFailedProcess` возвращают отказы, связанные с текущим состоянием процесса.
Возвращённый отказ позволяет зафиксировать транзакцию приложения. Если при таком отказе изменения приложения
нужно откатить, вызовите `orThrow()` на результате и дайте исключению выйти за границу транзакционного метода.

## Тесты

`ruslo-spring-boot-starter-test` добавляет `@ProcessEngineTest` и эмулятор: [testing.md](testing.md).
