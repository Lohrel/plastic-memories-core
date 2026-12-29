# Core Portability Boundary Rule

- `:core` and `:decision-runtime` MUST NEVER import `com.hypixel.hytale.*`, `net.minecraft.*`, `net.neoforged.*`, `org.bukkit.*`, `net.fabricmc.*`, or any other game-engine library.
- `:core` MUST NOT hardcode game-specific skill enums, gesture enums, block names, item IDs, or game-specific world rules. Skills and gestures enter `:core` strictly through data-driven catalogs (`SkillCatalog`, `DecisionTaxonomy`, `GestureCatalog`).
- Target Java 21 bytecode so `:core` runs natively on Java 21+ game servers and clients alike.
- Any violation fails `tools/audit-push.sh`.
