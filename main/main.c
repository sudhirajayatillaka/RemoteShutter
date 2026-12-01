/*
ESP32-C3 based remote shutter project.

Pin Config.
- Camera autofocus : GPIO 20
- Camera shutter release : GPIO 21
- Battery voltage / 2 : GPIO 1

*/

#include "esp_pm.h"
#include <stdio.h>
#include <stdlib.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "freertos/queue.h"
#include "driver/gpio.h"
#include "esp_log.h"
#include "esp_adc/adc_oneshot.h"
#include "esp_adc/adc_cali.h"
#include "esp_adc/adc_cali_scheme.h"

#define GPIO_OUTPUT_FOCUS 20
#define GPIO_OUTPUT_SHUTTER 21
#define GPIO_OUTPUT_PIN_SEL  ((1ULL<<GPIO_OUTPUT_FOCUS) | (1ULL<<GPIO_OUTPUT_SHUTTER))
#define BATT_ADC_UNIT      ADC_UNIT_1
#define BATT_ADC_CHANNEL   ADC_CHANNEL_1
#define BATT_ADC_ATTEN     ADC_ATTEN_DB_12
#define BATT_ADC_BITWIDTH  ADC_BITWIDTH_12
#define BATT_MAX_VOLT 4200
#define BATT_MIN_VOLT 3300

static const char *ADC_TAG = "BATT_ADC";
static const char *SHTTR_TAG = "SHTTR_TSK";

int onTimeMS = 0;
int offTimeMS = 0;

int read_batt_voltage(void)
{
    adc_oneshot_unit_handle_t adc1_handle;
    adc_oneshot_unit_init_cfg_t init_config = {
        .unit_id = BATT_ADC_UNIT,
    };
    ESP_ERROR_CHECK(adc_oneshot_new_unit(&init_config, &adc1_handle));
    adc_oneshot_chan_cfg_t chan_config = {
        .atten = BATT_ADC_ATTEN,
        .bitwidth = BATT_ADC_BITWIDTH,
    };
    ESP_ERROR_CHECK(adc_oneshot_config_channel(adc1_handle, BATT_ADC_CHANNEL, &chan_config));
    adc_cali_handle_t cali_handle = NULL;
    adc_cali_curve_fitting_config_t cali_config = {
        .unit_id = BATT_ADC_UNIT,
        .chan = BATT_ADC_CHANNEL,
        .atten = BATT_ADC_ATTEN,
        .bitwidth = BATT_ADC_BITWIDTH,
    };
    int raw_value = 0;
    int voltage_mv = 0;
    ESP_ERROR_CHECK(adc_oneshot_read(adc1_handle, BATT_ADC_CHANNEL, &raw_value));
    esp_err_t ret = adc_cali_create_scheme_curve_fitting(&cali_config, &cali_handle);
    if (ret == ESP_OK) {
        ESP_ERROR_CHECK(adc_cali_raw_to_voltage(cali_handle, raw_value, &voltage_mv));
        voltage_mv *= 2;
        ESP_LOGI(ADC_TAG, "GPIO 1 -> Raw: %d | Voltage: %d mV", raw_value, voltage_mv);
    } else {
        ESP_LOGW(ADC_TAG, "Calibration failed, raw value: %d", raw_value);
    }
    if (ret == ESP_OK && cali_handle != NULL) {
        ESP_ERROR_CHECK(adc_cali_delete_scheme_curve_fitting(cali_handle));
    }
    ESP_ERROR_CHECK(adc_oneshot_del_unit(adc1_handle));
    return voltage_mv;
}

int batt_percentage(int voltage_mv)
{
    int percent_val = (voltage_mv - BATT_MIN_VOLT)*100/(BATT_MAX_VOLT-BATT_MIN_VOLT);
    if (percent_val < 0) {
        percent_val = 0;
    } else if (percent_val > 100) {
        percent_val = 100;
    }
    return percent_val;
}

void shutter_task(void *pvParameters)
{
    ESP_LOGI(SHTTR_TAG, "Task started with onTimeMS: %d, offTimeMS: %d", onTimeMS, offTimeMS);
    while (1) {
        gpio_set_level(GPIO_OUTPUT_SHUTTER, 1);
        vTaskDelay(pdMS_TO_TICKS(onTimeMS));
        gpio_set_level(GPIO_OUTPUT_SHUTTER, 0);
        vTaskDelay(pdMS_TO_TICKS(offTimeMS));
    }
    vTaskDelete(NULL);
}

void app_main(void)
{
    esp_pm_config_t pm_config = {
        .max_freq_mhz = 160,
        .min_freq_mhz = 40,
        .light_sleep_enable = true
    };
    ESP_ERROR_CHECK(esp_pm_configure(&pm_config));
    
    gpio_config_t io_conf;
    io_conf.intr_type = GPIO_INTR_DISABLE;
    io_conf.mode = GPIO_MODE_OUTPUT;
    io_conf.pin_bit_mask = GPIO_OUTPUT_PIN_SEL;
    io_conf.pull_down_en = 0;
    io_conf.pull_up_en = 0;
    gpio_config(&io_conf);

    int batt_voltage = read_batt_voltage();
    int batt_percent = batt_percentage(batt_voltage);

    if (batt_percent == 0) {
        // forever deep sleep.
    }
    
}