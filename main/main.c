/*
ESP32-C3 based remote shutter project.

Pin Config.
- Camera autofocus : GPIO 20
- Camera shutter release : GPIO 21
- Battery voltage / 2 : GPIO 1

*/

#include <stdio.h>
#include <stdlib.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "freertos/queue.h"
#include "driver/gpio.h"

#define GPIO_OUTPUT_FOCUS 20
#define GPIO_OUTPUT_SHUTTER 21
#define GPIO_OUTPUT_PIN_SEL  ((1ULL<<GPIO_OUTPUT_FOCUS) | (1ULL<<GPIO_OUTPUT_SHUTTER))

void app_main(void)
{
    // Configure output gpio
    gpio_config_t io_conf;
    io_conf.intr_type = GPIO_INTR_DISABLE;
    io_conf.mode = GPIO_MODE_OUTPUT;
    io_conf.pin_bit_mask = GPIO_OUTPUT_PIN_SEL;
    io_conf.pull_down_en = 0;
    io_conf.pull_up_en = 0;
    gpio_config(&io_conf);
}