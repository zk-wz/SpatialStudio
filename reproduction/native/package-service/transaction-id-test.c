#include "transaction-id.h"
#include <assert.h>
#include <stdio.h>
#include <stdlib.h>

static int calls;
static ssize_t partial(void *buffer, size_t size, unsigned int flags) {
    assert(flags == GRND_NONBLOCK);
    if (calls++ == 0) { errno = EINTR; return -1; }
    size_t count = size > 3 ? 3 : size;
    memset(buffer, 0xab, count);
    return (ssize_t)count;
}
static ssize_t failed(void *buffer, size_t size, unsigned int flags) {
    (void)buffer; (void)size; (void)flags;
    errno = EAGAIN;
    return -1;
}
static ssize_t empty(void *buffer, size_t size, unsigned int flags) {
    (void)buffer; (void)size; (void)flags;
    return 0;
}
static int compare_ids(const void *a, const void *b) {
    return strcmp(a, b);
}
int main(void) {
    char id[64] = "old-transaction";
    assert(package_transaction_id(id, partial) == 0);
    assert(strcmp(id, "tx-abababababababababababababababab") == 0);
    assert(package_transaction_id(id, failed) == -1 && id[0] == '\0');
    strcpy(id, "old-transaction");
    assert(package_transaction_id(id, empty) == -1 && id[0] == '\0');
    char ids[4096][64];
    for (size_t i = 0; i < 4096; i++) {
        assert(package_transaction_id(ids[i], getrandom) == 0);
        assert(strlen(ids[i]) == 35);
    }
    qsort(ids, 4096, sizeof(ids[0]), compare_ids);
    for (size_t i = 1; i < 4096; i++) assert(strcmp(ids[i - 1], ids[i]) != 0);
    puts("transaction identity: partial/EINTR/failure/zero-read/4096 distinct IDs PASS");
    return 0;
}
