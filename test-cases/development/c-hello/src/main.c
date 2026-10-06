#include <stdio.h>

#include "hello.h"

int main(void)
{
    puts(hello_message());
    printf("19 + 23 = %d\n", add(19, 23));
    return 0;
}
