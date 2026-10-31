#define SECRET_API_SUBJECT_TO_CHANGE
#include <libsecret/secret.h>
#include <string.h>
#include <stdio.h>

/* Canned diagnostic item only. Never enumerate or print user credentials. */
static const SecretSchema schema = {
    "org.spatialstudio.CredentialFixture", SECRET_SCHEMA_NONE,
    {{"fixture", SECRET_SCHEMA_ATTRIBUTE_STRING}, {NULL, 0}}, 0, NULL, NULL, NULL, NULL, NULL, NULL, NULL
};
static gboolean legacy(const char *operation, const char *identifier) {
    SecretService *service = secret_service_get_sync(SECRET_SERVICE_OPEN_SESSION | SECRET_SERVICE_LOAD_COLLECTIONS, NULL, NULL);
    if (!service || g_strcmp0(secret_service_get_session_algorithms(service), "dh-ietf1024-sha256-aes128-cbc-pkcs7")) return FALSE;
    if (!strcmp(operation, "legacy-preserved")) {
        gboolean found = FALSE;
        GList *collections = secret_service_get_collections(service);
        for (GList *p = collections; p; p = p->next) {
            char *name = secret_collection_get_label(p->data);
            if (!g_strcmp0(name, identifier) && secret_collection_load_items_sync(p->data, NULL, NULL)) {
                GList *items = secret_collection_get_items(p->data);
                found = g_list_length(items) == 1;
                g_list_free_full(items, g_object_unref);
            }
            g_free(name);
        }
        g_list_free_full(collections, g_object_unref); g_object_unref(service); return found;
    }
    SecretValue *key = secret_value_new("SpatialStudio temporary legacy fixture", -1, "text/plain");
    GVariant *encoded = secret_service_encode_dbus_secret(service, key);
    secret_value_unref(key);
    char *owner = g_dbus_proxy_get_name_owner(G_DBUS_PROXY(service));
    GDBusConnection *bus = g_dbus_proxy_get_connection(G_DBUS_PROXY(service));
    GVariant *reply = NULL;
    gboolean ok = FALSE;
    if (!strcmp(operation, "legacy-create")) {
        GVariantBuilder props; g_variant_builder_init(&props, G_VARIANT_TYPE("a{sv}"));
        g_variant_builder_add(&props, "{sv}", "org.freedesktop.Secret.Collection.Label", g_variant_new_string(identifier));
        reply = g_dbus_connection_call_sync(bus, owner, "/org/freedesktop/secrets", "org.gnome.keyring.InternalUnsupportedGuiltRiddenInterface", "CreateWithMasterPassword",
            g_variant_new("(@a{sv}@(oayays))", g_variant_builder_end(&props), encoded), G_VARIANT_TYPE("(o)"), G_DBUS_CALL_FLAGS_NONE, 5000, NULL, NULL);
        if (reply) {
            char *path; g_variant_get(reply, "(o)", &path);
            SecretCollection *collection = secret_collection_new_for_dbus_path_sync(service, path, SECRET_COLLECTION_NONE, NULL, NULL);
            GHashTable *attrs = g_hash_table_new(g_str_hash, g_str_equal);
            g_hash_table_insert(attrs, "fixture", (void *)identifier);
            SecretValue *value = secret_value_new("SpatialStudio credential encryption fixture v1", -1, "text/plain");
            SecretItem *item = collection ? secret_item_create_sync(collection, &schema, attrs, "SpatialStudio legacy fixture", value, SECRET_ITEM_CREATE_NONE, NULL, NULL) : NULL;
            ok = item && secret_service_set_alias_to_dbus_path_sync(service, "default", path, NULL, NULL);
            if (ok) {
                GList one = { .data = collection };
                ok = secret_service_lock_sync(service, &one, NULL, NULL, NULL) == 1;
            }
            g_clear_object(&item); g_clear_object(&collection); secret_value_unref(value); g_hash_table_unref(attrs); g_free(path);
        }
    } else {
        char *path = secret_service_read_alias_dbus_path_sync(service, "default", NULL, NULL);
        if (path) {
            reply = g_dbus_connection_call_sync(bus, owner, "/org/freedesktop/secrets", "org.gnome.keyring.InternalUnsupportedGuiltRiddenInterface", "UnlockWithMasterPassword",
                g_variant_new("(o@(oayays))", path, encoded), G_VARIANT_TYPE("()"), G_DBUS_CALL_FLAGS_NONE, 5000, NULL, NULL);
            ok = reply != NULL; g_free(path);
        }
    }
    if (reply) g_variant_unref(reply);
    g_free(owner); g_object_unref(service); return ok;
}
int main(int argc, char **argv) {
    if (argc != 3 || strncmp(argv[2], "spatial-keyring-", 16) || strlen(argv[2]) > 80) return 2;
    const char *body = "SpatialStudio credential encryption fixture v1";
    GError *error = NULL;
    gboolean ok = FALSE;
    if (!strcmp(argv[1], "store")) {
        ok = secret_password_store_sync(&schema, SECRET_COLLECTION_DEFAULT, "SpatialStudio diagnostic fixture", body,
            NULL, &error, "fixture", argv[2], NULL);
    } else if (!strcmp(argv[1], "lookup")) {
        char *value = secret_password_lookup_sync(&schema, NULL, &error, "fixture", argv[2], NULL);
        ok = value && !strcmp(value, body);
        secret_password_free(value);
    } else if (!strcmp(argv[1], "clear")) {
        ok = secret_password_clear_sync(&schema, NULL, &error, "fixture", argv[2], NULL);
    } else if (!strcmp(argv[1], "legacy-create") || !strcmp(argv[1], "legacy-unlock") || !strcmp(argv[1], "legacy-preserved")) {
        ok = legacy(argv[1], argv[2]);
    }
    if (error) { g_error_free(error); ok = FALSE; }
    puts(ok ? "PASS" : "FAIL");
    return ok ? 0 : 1;
}
