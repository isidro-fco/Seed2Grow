# Componente principal de Seed2Grow.
# No se declara REQUIRES: el componente "main" depende de todos los componentes
# del build, lo que permite compilar igual con IDF 5.3 (json/mqtt incluidos en IDF)
# y con IDF >= 6.0 (json/mqtt vienen del Component Manager, ver idf_component.yml).
idf_component_register(
    SRCS
        "main.c"
        "relays.c"
        "bme280.c"
        "ssd1306.c"
        "sensors.c"
        "rgb.c"
        "control.c"
        "storage.c"
        "wifi_mqtt.c"
        "ble.c"
    INCLUDE_DIRS "."
)
