package com.revon.revoncustomer.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import com.bumptech.glide.Glide
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.revon.revoncustomer.HomeActivity
import com.revon.revoncustomer.MainActivity
import com.revon.revoncustomer.NotificationsActivity
import com.revon.revoncustomer.ProfileActivity
import com.revon.revoncustomer.R
import com.revon.revoncustomer.data.Filters

class ProfileFragment : Fragment(R.layout.fragment_profile), HomeActivity.Tab {
    private val home get() = requireActivity() as HomeActivity

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        heading(view.findViewById(R.id.profileTitle))
        val content = view.findViewById<LinearLayout>(R.id.profileContent)
        content.comfortableWidth()
        fun group(title: String) = content.addView(requireContext().textView(title, R.style.Text_Revon_Heading).apply { heading(this) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = requireContext().dp(28); bottomMargin = requireContext().dp(4) })
        fun row(icon: Int, title: String, subtitle: String?, onClick: () -> Unit) =
            content.addView(sheetRow(requireContext(), icon, title, subtitle, null, onClick))

        group("Your food")
        row(R.drawable.ic_receipt, "Orders", "Track and reorder") { home.openTab(R.id.navOrders) }
        row(R.drawable.ic_heart, "Favourites", "Restaurants and dishes you love") { home.openTab(R.id.navFavourites) }
        row(R.drawable.ic_tag, "Offers", "Lower prices near you") { home.explore(Filters(offers = true)) }
        group("Delivery and payment")
        row(R.drawable.ic_pin, "Saved places", "Home, office and more") { home.location.showSaved() }
        content.addView(sheetRow(requireContext(), R.drawable.ic_cash, "Cash on delivery", "The payment method for all orders", android.widget.Space(requireContext())) {}.apply {
            isClickable = false
            isFocusable = false
        })
        group("Account")
        row(R.drawable.ic_user, "Account details", "Name and mobile number") { startActivity(Intent(requireContext(), ProfileActivity::class.java)) }
        row(R.drawable.ic_bell, "Notifications", "Updates about your orders") { startActivity(Intent(requireContext(), NotificationsActivity::class.java)) }
        row(R.drawable.ic_settings, "Notification settings", "Choose what your phone shows") { openNotificationSettings() }
        row(R.drawable.ic_logout, "Sign out", null) { confirmSignOut() }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun scrollToTop() { view?.findViewById<NestedScrollView>(R.id.profileScroll)?.smoothScrollTo(0, 0) }

    private fun load() {
        val root = view ?: return
        val user = FirebaseAuth.getInstance().currentUser ?: return
        val name = root.findViewById<TextView>(R.id.profileName)
        val contact = root.findViewById<TextView>(R.id.profileContact)
        if (name.text.isBlank()) {
            name.text = user.displayName.orEmpty().ifBlank { "Revon customer" }
            contact.text = user.email
        }
        user.photoUrl?.let {
            root.findViewById<ImageView>(R.id.profileAvatar).apply {
                setPadding(0, 0, 0, 0)
                Glide.with(this).load(it).circleCrop().error(R.drawable.ic_user).into(this)
            }
        }
        FirebaseFirestore.getInstance().collection("customers").document(user.uid).get().addOnSuccessListener { doc ->
            if (view == null) return@addOnSuccessListener
            doc.getString("name")?.takeIf { it.isNotBlank() }?.let { name.text = it }
            contact.text = listOf(doc.getString("email").orEmpty().ifBlank { user.email.orEmpty() }, doc.getString("phone").orEmpty())
                .filter { it.isNotBlank() }.joinToString("\n")
        }
    }

    private fun openNotificationSettings() {
        val intent = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${requireContext().packageName}"))
        startActivity(intent)
    }

    private fun confirmSignOut() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Sign out of Revon?")
            .setMessage("Your orders stay saved in your account.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Sign out") { _, _ ->
                FirebaseAuth.getInstance().signOut()
                startActivity(Intent(requireContext(), MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
                requireActivity().finish()
            }.show()
    }
}
