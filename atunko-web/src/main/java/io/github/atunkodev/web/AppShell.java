package io.github.atunkodev.web;

import com.vaadin.flow.component.dependency.StyleSheet;
import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.component.page.ColorScheme;
import com.vaadin.flow.component.page.Push;
import com.vaadin.flow.server.AppShellSettings;
import com.vaadin.flow.theme.aura.Aura;
import io.github.reqstool.annotations.Requirements;

@Push
@StyleSheet(Aura.STYLESHEET)
@StyleSheet("atunko.css")
@ColorScheme(ColorScheme.Value.LIGHT_DARK)
@Requirements({"atunko:WEB_0005", "atunko:WEB_0005.1"})
public class AppShell implements AppShellConfigurator {

    @Override
    public void configurePage(AppShellSettings settings) {
        settings.addFavIcon("icon", "brand/atunko-icon.svg", "any");
    }
}
