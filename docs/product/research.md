# Продуктовые и технические референсы

| Источник | Что изучать |
| --- | --- |
| [Saleor Cloud](https://docs.saleor.io/quickstart/cloud) | Основной кандидат для проверки двух ролей. Матрица операций и ограничений приведена в [проекте API](../api.md). |
| [Instacart Developer Platform](https://docs.instacart.com/developer_platform_api/api/products/create_shopping_list_page/) | Ссылка на список покупок. Возможность сборки того же заказа сотрудником магазина не подтверждена. |
| [Ключи Instacart](https://docs.instacart.com/developer_platform_api/get_started/api-keys) | Получение ключа для разработки и продакшена. Ключ не хранить в Git или APK |
| [WooCommerce Android](https://github.com/woocommerce/woocommerce-android) | Пример рабочего Android-приложения для управления магазином, Compose и тестов |
| [Архитектура POS WooCommerce](https://github.com/woocommerce/woocommerce-android/blob/trunk/docs/pos-architecture.md) · [Тесты POS](https://github.com/woocommerce/woocommerce-android/blob/trunk/docs/pos-testing.md) | Режим кассы, состояние экранов и тестирование |
| [Element X Android — скриншотные тесты](https://github.com/element-hq/element-x-android/blob/develop/docs/screenshot_testing.md) | Paparazzi и проверка скриншотов в PR |
| [Платформа «Магнит Доставка»](https://www.magnit.com/upload/iblock/c15/ppvtl18xni3eknsmio6pbzcna1i4ejfx/servis-magnit-dostavka-pereshel-na-sobstvennuyu-it-platformu.pdf) | Основной продуктовый ориентир. Онлайн-заказ, обработка и сборка продуктов в рознице |
| [ERPNext Pick List](https://docs.frappe.io/erpnext/pick-list) | Разделение заказа, задания, позиций и партий |
| [МойСклад POS API](https://dev.moysklad.ru/doc/api/pos/1.0/) | Заказы и данные точки продаж |
| [МойСклад и Яндекс Доставка](https://yandex.ru/support/delivery-profile/ru/modules/my-warehouse) | Передача заказа внешней компании из системы магазина |
| [API экспресс-доставки](https://dostavka.yandex.ru/support/ru/api/express/quickstart) | Создание, оценка, подтверждение и отслеживание заявки |
| [Самовывоз Shopify](https://shopify.dev/docs/api/admin-graphql/latest/mutations/fulfillmentOrderLineItemsPreparedForPickup) | Готовность к получению как отдельное действие |
| [ГИС МТ, True API](https://docs.crpt.ru/gismt/True_API/) | Возможная проверка кодов при наличии доступа и согласованного сценария |

Внутренний API «Магнита» в проекте отсутствует. Модель B2B-доставки выбрана для нашей системы. Конкретный партнёр и доступ к его API остаются открытыми.


Для учебной цены красной икры: [«Ведомости», 1 марта 2007 года](https://www.vedomosti.ru/newspaper/articles/2007/03/01/dorogaya-ikra): оптовая цена весовой икры в феврале 2007 года составляла 1100–1200 ₽/кг, розничные наценки различались. Цена 169 ₽ за 100 г в прототипе — условный пример, а не подтверждённая цена конкретной банки.
