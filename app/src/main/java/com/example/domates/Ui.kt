package com.example.domates

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.card.MaterialCardView

/** Kodla ekran öğesi oluşturmak için küçük yardımcılar. */
object Ui {
    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun text(
        context: Context,
        value: CharSequence,
        sizeSp: Float = 14f,
        color: String = "#263238",
        bold: Boolean = false,
        topMarginDp: Int = 0
    ): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(Color.parseColor(color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(Ui.dp(context, 2).toFloat(), 1f)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(context, topMarginDp) }
    }

    /** İçine dikey LinearLayout konmuş beyaz kart döner: (kart, içerik). */
    fun card(context: Context, background: String = "#FFFFFF", topMarginDp: Int = 12): Pair<MaterialCardView, LinearLayout> {
        val card = MaterialCardView(context).apply {
            radius = dp(context, 14).toFloat()
            cardElevation = dp(context, 2).toFloat()
            setCardBackgroundColor(Color.parseColor(background))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(context, topMarginDp) }
        }
        val inner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(context, 16)
            setPadding(p, p, p, p)
        }
        card.addView(inner)
        return card to inner
    }
}
