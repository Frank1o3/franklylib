package com.frank1o3.franklylib.client.gui.style;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.Identifier;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class FranklyUiStylesTest {

    @Test
    public void inheritsThemeTokensAndComponentVariantsAndStates() {
        Identifier baseId = Identifier.fromNamespaceAndPath("test", "base");
        Identifier derivedId = Identifier.fromNamespaceAndPath("test", "derived");
        Map<Identifier, JsonObject> definitions = Map.of(
                baseId, json("""
                        {
                          "tokens": {
                            "palette": {"surface": "#112233"},
                            "accent": "#445566",
                            "spacing": {"small": 3}
                          },
                          "colors": {"background": "$palette.surface"},
                          "padding": "$spacing.small",
                          "components": {
                            "button": {
                              "background": "$palette.surface",
                              "variants": {
                                "primary": {
                                  "background": "$accent",
                                  "states": {"hover": {"hover_background": "$palette.surface"}}
                                }
                              }
                            }
                          }
                        }
                        """),
                derivedId, json("""
                        {
                          "extends": "test:base",
                          "tokens": {"accent": "#778899"},
                          "colors": {"text": "#AABBCC"},
                          "padding": "$spacing.small"
                        }
                        """));

        Map<Identifier, FranklyUiStyles.ResolvedTheme> resolved = FranklyUiStyles.resolveDefinitions(definitions);
        FranklyUiStyle derived = resolved.get(derivedId).style();

        assertEquals(0xFF112233, derived.background());
        assertEquals(0xFFAABBCC, derived.textColor());
        assertEquals(3, derived.padding());
        FranklyUiStyle button = FranklyUiStyles.resolveComponent(resolved.get(derivedId),
                "button", "primary", FranklyUiStyles.ComponentState.HOVER);
        assertEquals(0xFF778899, button.background());
        assertEquals(0xFF112233, button.hoverBackground());
    }

    @Test
    public void resolvesComponentBorderColorsForBaseVariantAndInteractionStates() {
        Identifier baseId = Identifier.fromNamespaceAndPath("test", "border_base");
        Identifier derivedId = Identifier.fromNamespaceAndPath("test", "border_derived");
        Map<Identifier, JsonObject> definitions = Map.of(
                baseId, json("""
                        {
                          "tokens": {"border": "#112233", "focus": "#445566", "hover": "#778899"},
                          "colors": {"border_color": "$border"},
                          "components": {
                            "button": {
                              "states": {
                                "focused": {"border_color": "$focus"},
                                "hover": {"border_color": "$hover"}
                              },
                              "variants": {
                                "primary": {
                                  "border_color": "#AABBCC",
                                  "states": {"focused": {"border_color": "#DDEEFF"}}
                                }
                              }
                            }
                          }
                        }
                        """),
                derivedId, json("""
                        {
                          "extends": "test:border_base",
                          "tokens": {"focus": "#ABCDEF"}
                        }
                        """));

        Map<Identifier, FranklyUiStyles.ResolvedTheme> resolved = FranklyUiStyles.resolveDefinitions(definitions);
        FranklyUiStyles.ResolvedTheme theme = resolved.get(derivedId);

        assertEquals(0xFF112233, theme.style().borderColor());
        assertEquals(0xFFABCDEF, FranklyUiStyles.resolveComponent(theme, "button", null,
                FranklyUiStyles.ComponentState.FOCUSED).borderColor());
        assertEquals(0xFF778899, FranklyUiStyles.resolveComponent(theme, "button", null,
                FranklyUiStyles.ComponentState.HOVER).borderColor());
        assertEquals(0xFFAABBCC, FranklyUiStyles.resolveComponent(theme, "button", "primary",
                FranklyUiStyles.ComponentState.IDLE).borderColor());
        assertEquals(0xFFDDEEFF, FranklyUiStyles.resolveComponent(theme, "button", "primary",
                FranklyUiStyles.ComponentState.FOCUSED).borderColor());
    }

    @Test
    public void rejectsCircularInheritanceAndUnknownTokens() {
        Identifier first = Identifier.fromNamespaceAndPath("test", "first");
        Identifier second = Identifier.fromNamespaceAndPath("test", "second");
        Identifier badToken = Identifier.fromNamespaceAndPath("test", "bad_token");

        Map<Identifier, FranklyUiStyles.ResolvedTheme> resolved = FranklyUiStyles.resolveDefinitions(Map.of(
                first, json("{\"extends\":\"test:second\"}"),
                second, json("{\"extends\":\"test:first\"}"),
                badToken, json("{\"colors\":{\"background\":\"$missing\"}}")));

        assertFalse(resolved.containsKey(first));
        assertFalse(resolved.containsKey(second));
        assertFalse(resolved.containsKey(badToken));
    }

    @Test
    public void rejectsUnknownComponentVariants() {
        Identifier id = Identifier.fromNamespaceAndPath("test", "variants");
        Map<Identifier, FranklyUiStyles.ResolvedTheme> resolved = FranklyUiStyles.resolveDefinitions(Map.of(
                id, json("{\"components\":{\"button\":{\"variants\":{\"primary\":{}}}}}")));

        assertThrows(IllegalArgumentException.class,
                () -> FranklyUiStyles.resolveComponent(resolved.get(id), "button", "secondary",
                        FranklyUiStyles.ComponentState.IDLE));
        assertTrue(resolved.containsKey(id));
    }

    @Test
    public void rejectsUnknownComponentStatesDuringDefinitionResolution() {
        Identifier id = Identifier.fromNamespaceAndPath("test", "invalid_state");
        Map<Identifier, FranklyUiStyles.ResolvedTheme> resolved = FranklyUiStyles.resolveDefinitions(Map.of(
                id, json("{\"components\":{\"button\":{\"states\":{\"hovered\":{\"background\":\"#112233\"}}}}}")));

        assertFalse(resolved.containsKey(id));
    }

    @Test
    public void rejectsStringBorderValuesInComponentDefinitions() {
        Identifier id = Identifier.fromNamespaceAndPath("test", "invalid_border");
        Map<Identifier, FranklyUiStyles.ResolvedTheme> resolved = FranklyUiStyles.resolveDefinitions(Map.of(
                id, json("""
                        {
                          "components": {
                            "button": {
                              "states": {"focused": {"border": "#112233"}}
                            }
                          }
                        }
                        """)));

        assertFalse(resolved.containsKey(id));
    }

    @Test
    public void selectsInteractionStateWithDisabledAndFocusPrecedence() {
        assertEquals(FranklyUiStyles.ComponentState.DISABLED,
                FranklyUiStyles.ComponentState.interactionState(false, true, true));
        assertEquals(FranklyUiStyles.ComponentState.FOCUSED,
                FranklyUiStyles.ComponentState.interactionState(true, true, true));
        assertEquals(FranklyUiStyles.ComponentState.HOVER,
                FranklyUiStyles.ComponentState.interactionState(true, true, false));
        assertEquals(FranklyUiStyles.ComponentState.IDLE,
                FranklyUiStyles.ComponentState.interactionState(true, false, false));
    }

    private static JsonObject json(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }
}
