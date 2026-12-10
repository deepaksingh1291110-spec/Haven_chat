// =====================================================================
// AboutText.kt  (app/src/main/java/com/haven/chat/ui/about/)   NEW
// WHAT: ALL the words shown on the "About Haven" screen, in ONE place.
//       To change the About page, edit only this file. AboutScreen.kt
//       just draws what is written here.
// TIPS: - Keep each text short: it is read on a phone.
//       - To add a feature, add one more Feature("title", "text") line.
//       - Do not put a dollar sign in these texts (Kotlin reads it as a
//         variable).
// =====================================================================
package com.haven.chat.ui.about

object AboutText {

    const val APP_NAME = "Haven Chat"

    const val TAGLINE = "Open-source AI that runs on your phone"

    const val DESCRIPTION =
        "Haven Chat is an open-source project for running local models. " +
        "The model runs on your phone, so you can chat with an AI without " +
        "a server and without an account."

    const val FEATURES_TITLE = "Highlights"

    // One highlight = a short title and one or two sentences.
    class Feature(val title: String, val text: String)

    val FEATURES: List<Feature> = listOf(
        Feature(
            "Runs on your phone",
            "The model runs on your device. Your chats are stored on the phone " +
                    "and are not sent to a server."
        ),
        Feature(
            "Two engines",
            "Run GGUF models with llama.cpp, or .litertlm models with LiteRT-LM " +
                    "on the CPU or the GPU."
        ),
        Feature(
            "Thinking mode",
            "See the model's thinking steps in a box you can open, and choose " +
                    "how long it thinks and how long it replies."
        ),
        Feature(
            "Long-term memory",
            "The model can save personal things from your chats and find them " +
                    "later with a quick keyword search, or a deeper search that " +
                    "understands meaning."
        ),
        Feature(
            "Private by design",
            "Models are copied into the app's private space, so no storage " +
                    "permission is needed. Deleted chats and memories are wiped " +
                    "from the database file."
        ),
        Feature(
            "You stay in control",
            "Edit or delete any saved memory, change the prompts, and tune " +
                    "settings like threads, context size and sampling."
        ),
        Feature(
            "Readable answers",
            "Answers show formatting, code blocks with a copy button, tables " +
                    "and math."
        )
    )

    const val FOOTER = "Your models. Your chats. Your phone."
}
