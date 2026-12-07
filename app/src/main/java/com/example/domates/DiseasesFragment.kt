package com.example.domates

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.fragment.app.Fragment

class DiseasesFragment : Fragment(R.layout.fragment_list) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val container = view.findViewById<LinearLayout>(R.id.listContainer)
        container.addView(Ui.text(ctx, "Hastalıklar", 20f, "#1B5E20", bold = true))
        container.addView(
            Ui.text(ctx, "Uygulamanın tanıyabildiği domates hastalıkları. Ayrıntı ve öneriler için karta dokunun.", 13f, "#78909C")
        )

        DiseaseNames.diseases.forEach { raw ->
            val (card, inner) = Ui.card(ctx)
            inner.addView(Ui.text(ctx, DiseaseNames.display(raw), 17f, bold = true))
            DiseaseAdviceRepository.get(raw)?.let {
                inner.addView(Ui.text(ctx, it.about, 14f, "#455A64", topMarginDp = 4))
            }
            inner.addView(Ui.text(ctx, "Belirtiler, nedeni ve öneriler →", 13f, "#2E7D32", bold = true, topMarginDp = 8))
            card.setOnClickListener { DiseaseDialogs.showFull(ctx, raw) }
            container.addView(card)
        }

        container.addView(Ui.text(ctx, DiseaseDialogs.DISCLAIMER, 12f, "#78909C", topMarginDp = 16))
    }
}
