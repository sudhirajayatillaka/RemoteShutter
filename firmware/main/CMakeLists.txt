idf_component_register(SRCS "main.c"
                    PRIV_REQUIRES esp_adc bt nvs_flash esp_timer esp_pm
                    INCLUDE_DIRS "."
                    REQUIRES esp_driver_gpio)