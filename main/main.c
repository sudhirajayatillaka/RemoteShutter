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
#include <string.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "freertos/queue.h"
#include "driver/gpio.h"
#include "esp_log.h"
#include "esp_adc/adc_oneshot.h"
#include "esp_adc/adc_cali.h"
#include "esp_adc/adc_cali_scheme.h"
#include "host/ble_hs.h"
#include "host/ble_uuid.h"
#include "host/util/util.h"
#include "nimble/ble.h"
#include "nimble/nimble_port.h"
#include "nimble/nimble_port_freertos.h"
#include "services/gatt/ble_svc_gatt.h"
#include "services/gap/ble_svc_gap.h"
#include "nvs_flash.h"

#define DEVICE_NAME "RemoteShutter"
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

/* battery level service */
static const ble_uuid16_t batt_level_svc_uuid = BLE_UUID16_INIT(0x180F);
static uint8_t batt_level_chr_val = 0;
static uint16_t batt_level_chr_val_handle;
static const ble_uuid16_t batt_level_chr_uuid = BLE_UUID16_INIT(0x2A19);

/* shutter timer service */
static const ble_uuid128_t shttr_timer_svc_uuid = BLE_UUID128_INIT(0xf0, 0x1d, 0x81, 0xe9,
                                                                   0x87, 0x6c, 0x6b, 0xa7,
                                                                   0x87, 0x49, 0xd0, 0x3a,
                                                                   0x5a, 0x01, 0x17, 0xb7);
static int shttr_onTimeMS_val = 0;
static uint16_t shttr_onTimeMS_val_handle;
static const ble_uuid128_t shttr_onTimeMS_chr_uuid = BLE_UUID128_INIT(0xf6, 0xb7, 0x73, 0x50,
                                                                      0x30, 0x79, 0x53, 0x86,
                                                                      0xc0, 0x4e, 0x86, 0xf3,
                                                                      0xf6, 0x19, 0xc0, 0xf5);
static int shttr_offTimeMS_val = 0;
static uint16_t shttr_offTimeMS_val_handle;
static const ble_uuid128_t shttr_offTimeMS_chr_uuid = BLE_UUID128_INIT(0xa7, 0x71, 0x39, 0xb4,
                                                                      0xb5, 0xdb, 0x0a, 0x9a,
                                                                      0x94, 0x48, 0xb8, 0x89,
                                                                      0x5e, 0xb9, 0x89, 0x5e);

/* shutter mode service */
static const ble_uuid128_t shttr_mode_svc_uuid = BLE_UUID128_INIT(0x2a, 0x5a, 0x22, 0x1f,
                                                                   0x2a, 0x87, 0x24, 0x80,
                                                                   0xe2, 0x41, 0x27, 0x5e,
                                                                   0x44, 0x6f, 0xcb, 0x5f);
static uint8_t shttr_mode_val = 0;
static uint16_t shttr_mode_val_handle;
static const ble_uuid128_t shttr_mode_chr_uuid = BLE_UUID128_INIT(0x10, 0x08, 0x6c, 0xb2,
                                                                  0xf4, 0xd0, 0x86, 0x88,
                                                                  0x97, 0x45, 0x5b, 0xea,
                                                                  0x03, 0x16, 0x49, 0x64);

static int batt_level_chr_access_cb(uint16_t conn_handle, uint16_t attr_handle, struct ble_gatt_access_ctxt *ctxt, void *arg) 
{
    int rc;
    switch (ctxt->op) {
    case BLE_GATT_ACCESS_OP_READ_CHR:
        batt_level_chr_val = batt_percentage(read_batt_voltage());
        rc = os_mbuf_append(ctxt->om, &batt_level_chr_val, sizeof(batt_level_chr_val));
        return rc == 0 ? 0 : BLE_ATT_ERR_INSUFFICIENT_RES;
    default:
        return BLE_ATT_ERR_UNLIKELY;
    }
}

static int shttr_onTimeMS_chr_access_cb(uint16_t conn_handle, uint16_t attr_handle, struct ble_gatt_access_ctxt *ctxt, void *arg) 
{
    int rc;
    switch (ctxt->op) {
    case BLE_GATT_ACCESS_OP_READ_CHR:
        rc = os_mbuf_append(ctxt->om, &shttr_onTimeMS_val, sizeof(shttr_onTimeMS_val));
        return rc == 0 ? 0 : BLE_ATT_ERR_INSUFFICIENT_RES;
    case BLE_GATT_ACCESS_OP_WRITE_CHR:
        if (ctxt->om->om_len != sizeof(shttr_onTimeMS_val)) {
            return BLE_ATT_ERR_INVALID_ATTR_VALUE_LEN;
        }
        memcpy(&shttr_onTimeMS_val, ctxt->om->om_data, sizeof(shttr_onTimeMS_val));
        ESP_LOGI(SHTTR_TAG, "onTimeMS set to: %d", shttr_onTimeMS_val);
        return 0;
    default:
        return BLE_ATT_ERR_UNLIKELY;
    }
}

static int shttr_offTimeMS_chr_access_cb(uint16_t conn_handle, uint16_t attr_handle, struct ble_gatt_access_ctxt *ctxt, void *arg) 
{
    int rc;
    switch (ctxt->op) {
    case BLE_GATT_ACCESS_OP_READ_CHR:
        rc = os_mbuf_append(ctxt->om, &shttr_offTimeMS_val, sizeof(shttr_offTimeMS_val));
        return rc == 0 ? 0 : BLE_ATT_ERR_INSUFFICIENT_RES;
    case BLE_GATT_ACCESS_OP_WRITE_CHR:
        if (ctxt->om->om_len != sizeof(shttr_offTimeMS_val)) {
            return BLE_ATT_ERR_INVALID_ATTR_VALUE_LEN;
        }
        memcpy(&shttr_offTimeMS_val, ctxt->om->om_data, sizeof(shttr_offTimeMS_val));
        ESP_LOGI(SHTTR_TAG, "offTimeMS set to: %d", shttr_offTimeMS_val);
        return 0;
    default:
        return BLE_ATT_ERR_UNLIKELY;
    }
}

static TaskHandle_t shutter_task_handle = NULL;
void shutter_task(void *pvParameters)
{
    ESP_LOGI(SHTTR_TAG, "Task started with onTimeMS: %d, offTimeMS: %d", shttr_onTimeMS_val, shttr_offTimeMS_val);
    while (1) {
        gpio_set_level(GPIO_OUTPUT_SHUTTER, 1);
        if (ulTaskNotifyTake(pdTRUE, pdMS_TO_TICKS(shttr_onTimeMS_val)) > 0) {
            break;
        }
        gpio_set_level(GPIO_OUTPUT_SHUTTER, 0);
        if (ulTaskNotifyTake(pdTRUE, pdMS_TO_TICKS(shttr_offTimeMS_val)) > 0) {
            break;
        }
    }
    gpio_set_level(GPIO_OUTPUT_SHUTTER, 0);
    shutter_task_handle = NULL;
    vTaskDelete(NULL);
}

static int shttr_mode_chr_access_cb(uint16_t conn_handle, uint16_t attr_handle, struct ble_gatt_access_ctxt *ctxt, void *arg) 
{
    int rc;
    switch (ctxt->op) {
    case BLE_GATT_ACCESS_OP_READ_CHR:
        rc = os_mbuf_append(ctxt->om, &shttr_mode_val, sizeof(shttr_mode_val));
        return rc == 0 ? 0 : BLE_ATT_ERR_INSUFFICIENT_RES;
    case BLE_GATT_ACCESS_OP_WRITE_CHR:
        if (ctxt->om->om_len != sizeof(shttr_mode_val)) {
            return BLE_ATT_ERR_INVALID_ATTR_VALUE_LEN;
        }
        memcpy(&shttr_mode_val, ctxt->om->om_data, sizeof(shttr_mode_val));
        ESP_LOGI(SHTTR_TAG, "mode set to: %d", shttr_mode_val);
        if (shttr_mode_val == 1 && shutter_task_handle == NULL) {
            xTaskCreate(shutter_task, "shutter_task", 2048, NULL, 5, &shutter_task_handle);
        } else if (shttr_mode_val == 0) {
            if (shutter_task_handle != NULL) {
                xTaskNotifyGive(shutter_task_handle);
                ESP_LOGI(SHTTR_TAG, "Shutter task stopped");
            }
            gpio_set_level(GPIO_OUTPUT_SHUTTER, 0);
        } else if (shttr_mode_val == 2) {
            if (shutter_task_handle != NULL) {
                xTaskNotifyGive(shutter_task_handle);
                ESP_LOGI(SHTTR_TAG, "Shutter task stopped");
            }
            gpio_set_level(GPIO_OUTPUT_SHUTTER, 1);
        }
        return 0;
    default:
        return BLE_ATT_ERR_UNLIKELY;
    }
}

static const struct ble_gatt_svc_def gatt_svr_svcs[] = {
    {
        .type = BLE_GATT_SVC_TYPE_PRIMARY,
        .uuid = &batt_level_svc_uuid.u,
        .characteristics = (struct ble_gatt_chr_def[]) { {
                .uuid = &batt_level_chr_uuid.u,
                .access_cb = batt_level_chr_access_cb,
                .val_handle = &batt_level_chr_val_handle,
                .flags = BLE_GATT_CHR_F_READ | BLE_GATT_CHR_F_NOTIFY,
            }, {
                0, /* No more characteristics in this service. */
            } },
    },

    {
        .type = BLE_GATT_SVC_TYPE_PRIMARY,
        .uuid = &shttr_timer_svc_uuid.u,
        .characteristics = (struct ble_gatt_chr_def[]) { {
                .uuid = &shttr_onTimeMS_chr_uuid.u,
                .access_cb = shttr_onTimeMS_chr_access_cb,
                .val_handle = &shttr_onTimeMS_val_handle,
                .flags = BLE_GATT_CHR_F_READ | BLE_GATT_CHR_F_WRITE,
            }, {
                .uuid = &shttr_offTimeMS_chr_uuid.u,
                .access_cb = shttr_offTimeMS_chr_access_cb,
                .val_handle = &shttr_offTimeMS_val_handle,
                .flags = BLE_GATT_CHR_F_READ | BLE_GATT_CHR_F_WRITE,
            }, {
                0, /* No more characteristics in this service. */
            } },
    },

    {
        .type = BLE_GATT_SVC_TYPE_PRIMARY,
        .uuid = &shttr_mode_svc_uuid.u,
        .characteristics = (struct ble_gatt_chr_def[]) { {
                .uuid = &shttr_mode_chr_uuid.u,
                .access_cb = shttr_mode_chr_access_cb,
                .val_handle = &shttr_mode_val_handle,
                .flags = BLE_GATT_CHR_F_READ | BLE_GATT_CHR_F_WRITE,
            }, {
                0, /* No more characteristics in this service. */
            } },
    },
    {
        0, /* No more services. */
    },
};

static int gap_event_cb(struct ble_gap_event *event, void *arg)
{
    switch (event->type) {
    case BLE_GAP_EVENT_CONNECT:
        if (event->connect.status == 0) {
            ESP_LOGI("BLE", "Connected");
        } else {
            ble_gap_adv_start(
                BLE_ADDR_PUBLIC,
                NULL,
                BLE_HS_FOREVER,
                &(struct ble_gap_adv_params){
                    .conn_mode = BLE_GAP_CONN_MODE_UND,
                    .disc_mode = BLE_GAP_DISC_MODE_GEN,
                },
                gap_event_cb,
                NULL);
        }
        break;

    case BLE_GAP_EVENT_DISCONNECT:
        ESP_LOGI("BLE", "Disconnected");
        ble_gap_adv_start(
            BLE_OWN_ADDR_PUBLIC,
            NULL,
            BLE_HS_FOREVER,
            &(struct ble_gap_adv_params){
                .conn_mode = BLE_GAP_CONN_MODE_UND,
                .disc_mode = BLE_GAP_DISC_MODE_GEN,
            },
            gap_event_cb,
            NULL);
        break;

    default:
        break;
    }

    return 0;
}

static void on_ble_sync(void)
{
    int rc;
    uint8_t own_addr_type;

    rc = ble_hs_id_infer_auto(0, &own_addr_type);
    if (rc != 0) {
        ESP_LOGE("BLE", "Failed to determine address: %d", rc);
        return;
    }

    struct ble_hs_adv_fields fields = {0};

    fields.flags =
        BLE_HS_ADV_F_DISC_GEN |
        BLE_HS_ADV_F_BREDR_UNSUP;

    fields.name = (uint8_t *)DEVICE_NAME;
    fields.name_len = strlen(DEVICE_NAME);
    fields.name_is_complete = 1;

    rc = ble_gap_adv_set_fields(&fields);
    if (rc != 0) {
        ESP_LOGE("BLE", "Failed to set advertising fields: %d", rc);
        return;
    }

    struct ble_gap_adv_params adv_params = {
        .conn_mode = BLE_GAP_CONN_MODE_UND,
        .disc_mode = BLE_GAP_DISC_MODE_GEN,
    };

    rc = ble_gap_adv_start(
        own_addr_type,
        NULL,
        BLE_HS_FOREVER,
        &adv_params,
        gap_event_cb,
        NULL);

    if (rc != 0) {
        ESP_LOGE("BLE", "Failed to start advertising: %d", rc);
    }
}

static void on_ble_reset(int reason)
{
    ESP_LOGE("BLE", "Resetting; reason=%d", reason);
}

static void nimble_host_task(void *param)
{
    ESP_LOGI("BLE", "NimBLE host task started");

    nimble_port_run(); /* Blocks while the NimBLE host runs */

    nimble_port_freertos_deinit();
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

    esp_err_t ret = nvs_flash_init();
    if (ret == ESP_ERR_NVS_NO_FREE_PAGES ||
        ret == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        ESP_ERROR_CHECK(nvs_flash_erase());
        ret = nvs_flash_init();
    }
    ESP_ERROR_CHECK(ret);

    nimble_port_init();
    ble_svc_gatt_init();
    ble_svc_gap_init();
    ble_svc_gap_device_name_set(DEVICE_NAME);
    ble_gatts_count_cfg(gatt_svr_svcs);
    ble_gatts_add_svcs(gatt_svr_svcs);

    ble_hs_cfg.sync_cb = on_ble_sync;
    ble_hs_cfg.reset_cb = on_ble_reset;

    nimble_port_freertos_init(nimble_host_task);
}