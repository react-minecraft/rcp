<div align="center">

<a href="https://git.io/typing-svg"><img src="https://readme-typing-svg.demolab.com?font=Manrope&weight=700&size=38&pause=1000&color=EB2544&background=FFFFFF00&center=true&vCenter=true&width=700&lines=React+RCP;Models+for+React+AntiCheat" alt="React RCP Typing SVG"/></a>

<p>Модели React и подключение сервера к сайту</p>

<p>
  <a href="https://github.com/react-minecraft/rcp/actions/workflows/build.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/react-minecraft/rcp/build.yml?style=plastic&label=build&logo=github&logoColor=white" alt="Build">
  </a>
  <a href="https://github.com/react-minecraft/rcp/releases/tag/nightly">
    <img src="https://img.shields.io/badge/Nightly-EB2544?style=plastic&logo=github&logoColor=white" alt="Nightly">
  </a>
  <a href="https://github.com/react-minecraft/rcp/blob/master/LICENSE">
    <img src="https://img.shields.io/github/license/react-minecraft/rcp?style=plastic&logo=opensourceinitiative&logoColor=white" alt="License">
  </a>
</p>

<p>
  <a href="https://react-ac.space"><img src="https://img.shields.io/badge/Website-EB2544?style=plastic&logo=googlechrome&logoColor=white" alt="Website"/></a>
  <a href="https://t.me/react_ac"><img src="https://img.shields.io/badge/Telegram-26A5E4?style=plastic&logo=telegram&logoColor=white" alt="Telegram"/></a>
  <a href="https://t.me/react_ac_support"><img src="https://img.shields.io/badge/Support-555555?style=plastic&logo=telegram&logoColor=white" alt="Support"/></a>
</p>

</div>

---

## Что это?

- Тут живут модели React: **React Neuron 2.0** (×1), **React Layer 2.0** (×2) и **React Mind 1.0** (×4) `Preview`, а ещё подключение сервера к
  [react-ac.space](https://www.react-ac.space).
- Плагин сам скачивает подписанный стабильный релиз RCP в `plugins/React/.rcp/providers/`, когда он доступен под API 2.
- Для проверки nightly возьмите `react-inference-rcp-*.jar` из [GitHub Nightly](https://github.com/react-minecraft/rcp/releases/tag/nightly), положите его в эту папку и выполните `/react reboot rcp`.

---

## Привязка сервера

| Команда             | Что делает                                                                |
|---------------------|---------------------------------------------------------------------------|
| `/react link`       | Печатает ссылку и код; открываете ссылку, входите и подтверждаете сервер  |
| `/react link <код>` | Привязывает по коду со страницы сервера на сайте (код начинается с `rx_`) |
| `/react link check` | Показывает, к какому серверу привязан ключ и какие модели включены        |

> [!IMPORTANT]
> При привязке сервер получает свой ключ ed25519, им подписывается каждый запрос к сайту. Ключ лежит в
> `plugins/React/.rcp/react-inference-rcp/.link` в зашифрованном виде и привязан к этой установке (UUID основного мира, порт
> и machine-id). Скопировали `.link` на другую машину - он не откроется, просто привяжите сервер заново.

---

## Настройки

Всё лежит в `plugins/React/.rcp/react-inference-rcp/` и перечитывается по `/react reload`.

По умолчанию RCP использует все модели, включённые для сервера на сайте. Чтобы оставить одну,
создайте в этом каталоге `config.yml` со строкой `model-id: neuron`. Если модель отключена или
недоступна, запросы не отправляются. Неизвестный ID вызывает ошибку конфигурации.
Чтобы снять ограничение, удалите ключ `model-id`.

| Модель | ID | Старый ID |
|---|---|---|
| React Neuron 2.0 | `neuron` | `flower/baseline` |
| React Layer 2.0 | `layer` | `flower/ultra` |
| React Mind 1.0 `Preview` | `mind` | `vector/preview` |

Старые ID по-прежнему работают. При запуске RCP один раз пишет в лог предупреждение с новым ID.
Файл `config.yml` RCP только читает.

В `InferenceAPI.modelIds()` и новых результатах используются короткие ID.
`ModelId.fromIdentity(...)` принимает оба варианта. Используйте `ModelId.NEURON`, `ModelId.LAYER`
и `ModelId.MIND`. Старые имена enum сохранены для совместимости с `switch` и сериализацией.

При запросах к аккаунту RCP передаёт `X-React-Model-Ids: canonical` и принимает оба формата ответа.
В запросах на анализ вместе с `model-id` передаются `model-family` и `model-name` для старых серверов.

| Файл                | Ключ               | По умолчанию | Описание                                        |
|---------------------|--------------------|--------------|-------------------------------------------------|
| `connection.yml`    | `timeouts.connect` | `10s`        | Время на установку соединения с сайтом          |
| `connection.yml`    | `timeouts.call`    | `10s`        | Время на ответ модели                           |
| `connection.yml`    | `heartbeat`        | `true`       | Раз в минуту передавать состояние привязанного сервера в кабинет |
| `connection.yml`    | `remote-update`    | `true`       | Принимать из кабинета запрос на подготовку обновлений |
| `capture.yml`       | `enabled`          | `false`      | Отправлять на сайт запись боёв                  |
| `capture.yml`       | `mobs`             | `false`      | Записывать и мобов рядом, а не только игроков и кристаллы |
| `capture.yml`       | `blocks`           | `true`       | Записывать блоки вокруг игрока                  |
| `models/flower.yml` | `step`             | `10`         | Через сколько поворотов отправлять окно React Neuron 2.0 и React Layer 2.0  |
| `models/vector.yml` | `combat-ticks`     | `64`         | Сколько тиков после удара игрок считается в бою |
| `actions.yml`       | `link.*`           |              | Сообщения и звуки команды `/react link`         |

В `actions.yml` работают плейсхолдеры `{url}`, `{code}`, `{minutes}`, `{server}`, `{models}`, `{reason}`.

---

### Когда собираются кадры React Mind 1.0

Когда React Mind 1.0 выключена, RCP пропускает чтение целей на серверном потоке, если кадры никому не нужны. Подписка на поток или обработчик `ModelFrameEvent` автоматически возобновляет сбор. При включённой модели кадры продолжают поступать во время ожидания предыдущего ответа. Дополнительных настроек не требуется.

### Запись боёв

Выключена, пока в `capture.yml` не стоит `enabled: true`. Приём записей на сайте пока не запущен: включать рано. Тогда привязанный сервер отправляет на сайт то, что игрок делал в бою, с таймингом пакетов: движения, удары, действия с предметами и блоками, предмет в руке, цели и блоки вокруг, а также UUID игрока и версии протокола. Имена, чат, IP и остальное содержимое инвентаря не отправляются. Предупредите игроков о записи боёв. Нужна версия React с поддержкой записи, на более старой RCP один раз пишет предупреждение. Формат описан в [protocol/capture](protocol/capture/README.md).

### Состояние сервера в кабинете

На поддерживаемых платформах RCP отправляет число игроков и лимит, MOTD, TPS, MSPT, память JVM, загрузку процесса, версии Minecraft, платформы, плагина и RCP, время работы и состояние обновления. Иконка `server-icon.png` до 64 КиБ передаётся при изменении или по запросу кабинета. Отключить отчёты можно через `heartbeat: false` в `connection.yml`.

При `remote-update: true` владелец может запросить проверку обновлений через кабинет. React сам проверяет подписи и учитывает `enabled` и `pin` в настройках обновлений. Для применения загруженных JAR нужен перезапуск. Выключите `remote-update`, если хотите оставить только отображение состояния сервера.

## Сборка исходников

Для сборки нужен JDK 21.

1. `git clone https://github.com/react-minecraft/rcp.git`
2. `cd rcp`
3. `./gradlew build`
4. Jar будет лежать в `build/libs/`

Чтобы проверить свою сборку на сервере, положите jar в `plugins/React/.rcp/providers/` и выключите
`enabled` в `plugins/React/update/rcp/React.yml`, чтобы плагин не подготовил обновление на замену вашей сборки.

---

## Свой RCP

Шаблон с пояснениями лежит в [example-rcp](https://github.com/react-minecraft/example-rcp).

---

## Лицензия

RCP распространяется под MIT — см. [LICENSE](LICENSE).
