package com.revon.revoncustomer.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.revon.revoncustomer.data.Cart
import com.revon.revoncustomer.data.FavouritesStore

/** Every screen: edge-to-edge with dark bar icons, and the saved cart and favourites loaded. */
abstract class RevonActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        revonEdgeToEdge()
        Cart.load(this)
        FavouritesStore.load(this)
    }
}
