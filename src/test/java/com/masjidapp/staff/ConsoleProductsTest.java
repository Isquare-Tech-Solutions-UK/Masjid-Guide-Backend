package com.masjidapp.staff;

import static org.assertj.core.api.Assertions.assertThat;

import com.masjidapp.staff.ConsoleRequests.ProductsInput;
import com.masjidapp.staff.ConsoleViews.Products;
import org.junit.jupiter.api.Test;

/** Which products a masjid gets, with pricing on and off (launch). Free never has the Application (MG-218, B11). */
class ConsoleProductsTest {

    @Test
    void launchGivesEveryOtherProductByDefault() {
        assertThat(ConsoleService.products("free", null, false)).isEqualTo(new Products(false, true, true));
        assertThat(ConsoleService.products("starter", null, false)).isEqualTo(new Products(true, true, true));
    }

    @Test
    void freeHasNoApplicationEvenAtLaunch() {
        assertThat(ConsoleService.products("free", new ProductsInput(true, true, true), false))
                .isEqualTo(new Products(false, true, true));
    }

    @Test
    void pricedFreeHasNoApplication() {
        assertThat(ConsoleService.products("free", new ProductsInput(true, true, false), true))
                .isEqualTo(new Products(false, true, false));
        assertThat(ConsoleService.products("starter", null, true)).isEqualTo(new Products(true, true, false));
    }
}
