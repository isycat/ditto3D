//! What an archive says about its graphs: names, settings, presets and outputs.

use open_sbsar::Package;
use roxmltree::{Document, Node, ParsingOptions};
use serde::Serialize;

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Description {
    pub graphs: Vec<Graph>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Graph {
    pub label: String,
    pub description: String,
    pub category: String,
    pub keywords: String,
    pub author: String,
    /// The setting for the main picture input of a filter, if the file names one.
    pub main_input: String,
    pub settings: Vec<Setting>,
    pub presets: Vec<Preset>,
    pub outputs: Vec<Output>,
}

#[derive(Clone, Copy, Debug, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub enum Kind {
    Float,
    Int,
    Switch,
    Choice,
    Color,
    Angle,
    Text,
    Picture,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Setting {
    pub id: String,
    pub label: String,
    pub group: String,
    pub description: String,
    pub kind: Kind,
    /// One to four numbers. Empty for a text or a picture.
    pub default: Vec<f64>,
    pub default_text: String,
    pub min: Vec<f64>,
    pub max: Vec<f64>,
    pub step: Option<f64>,
    /// Values outside `min` to `max` are not allowed.
    pub clamp: bool,
    pub choices: Vec<Choice>,
    /// The setting shows only when this expression on other settings holds. Empty: always.
    pub visible_if: String,
    /// A picture setting that takes a gray picture.
    pub gray: bool,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Choice {
    pub value: i32,
    pub label: String,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Preset {
    pub label: String,
    /// The setting's id and its numbers, or its text.
    pub values: Vec<(String, crate::render::Value)>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Output {
    pub id: String,
    pub label: String,
    /// What the output is for, such as `baseColor`. Empty when only the names tell it.
    pub usages: Vec<String>,
    pub color_space: String,
    pub channels: usize,
}

pub fn describe(package: &Package) -> Description {
    let graphs = package.graphs().iter().map(|graph| {
        let document = Document::parse_with_options(graph.description(), ParsingOptions { allow_dtd: true, ..Default::default() }).ok();
        let described = document.as_ref().and_then(|d| d.descendants().find(|n| n.has_tag_name("graph")));
        let settings = described.map(settings).unwrap_or_default();
        Graph {
            label: described.map(|g| text(g, "label")).filter(|l| !l.is_empty()).unwrap_or_else(|| name_of(graph.path())),
            description: described.map(|g| text(g, "description")).unwrap_or_default(),
            category: described.map(|g| text(g, "category")).unwrap_or_default(),
            keywords: described.map(|g| text(g, "keywords")).unwrap_or_default(),
            author: described.map(|g| text(g, "author")).unwrap_or_default(),
            main_input: described.map(|g| text(g, "primaryinput")).unwrap_or_default(),
            presets: described.map(|g| presets(g, &settings)).unwrap_or_default(),
            settings: settings.into_iter().map(|(_, s)| s).collect(),
            outputs: graph
                .outputs()
                .iter()
                .filter(|o| o.is_image)
                .map(|o| Output {
                    id: o.identifier.clone(),
                    label: o.label.clone().unwrap_or_default(),
                    usages: o.usages.clone(),
                    color_space: o.colorspace.clone().unwrap_or_default(),
                    channels: graph.output_format(&o.identifier).map_or(4, |(_, channels)| channels),
                })
                .collect(),
        }
    });
    Description { graphs: graphs.collect() }
}

/// The settings with the numbers that presets know them by.
fn settings(graph: Node) -> Vec<(String, Setting)> {
    let groups: Vec<(String, String)> =
        tags(graph, "guigroup").map(|g| (text(g, "identifier"), text(g, "label"))).filter(|(_, label)| !label.is_empty()).collect();
    tags(graph, "input").filter_map(|input| setting(input, &groups)).collect()
}

fn setting(input: Node, groups: &[(String, String)]) -> Option<(String, Setting)> {
    let gui = tags(input, "inputgui").next();
    let shown = |name: &str| gui.map(|g| text(g, name)).unwrap_or_default();
    let choices: Vec<Choice> = tags(input, "guicomboboxitem")
        .filter_map(|c| Some(Choice { value: text(c, "value").trim().parse().ok()?, label: text(c, "text") }))
        .collect();
    let kind = match (text(input, "type").trim().parse::<u32>().ok()?, shown("widget").as_str()) {
        (5, _) => Kind::Picture,
        (6, _) => Kind::Text,
        (4, "togglebutton") => Kind::Switch,
        (4, "combobox") if !choices.is_empty() => Kind::Choice,
        (4 | 8..=10, _) => Kind::Int,
        (0, "angle") => Kind::Angle,
        (2 | 3, "color") => Kind::Color,
        (0..=3, _) => Kind::Float,
        _ => return None,
    };
    let id = text(input, "identifier");
    let range = input.descendants().find(|n| n.has_attribute("min") || n.has_attribute("max"));
    let ranged = |name: &str| range.map(|r| text(r, name)).unwrap_or_default();
    let group = shown("group");
    let numeric = !matches!(kind, Kind::Picture | Kind::Text);
    Some((
        text(input, "uid"),
        Setting {
            label: Some(shown("label")).filter(|l| !l.is_empty()).unwrap_or_else(|| id.clone()),
            group: groups.iter().find(|(name, _)| *name == group).map_or(group, |(_, label)| label.clone()),
            description: shown("description"),
            default: if numeric { numbers(&text(input, "default")) } else { vec![] },
            default_text: if kind == Kind::Text { text(input, "default") } else { String::new() },
            min: numbers(&ranged("min")),
            max: numbers(&ranged("max")),
            step: numbers(&ranged("step")).first().copied().filter(|s| *s > 0.0),
            clamp: matches!(ranged("clamp").as_str(), "on" | "true" | "1"),
            visible_if: shown("visibleif"),
            gray: tags(input, "guiimage").any(|g| text(g, "colortype").contains("gray")),
            choices,
            kind,
            id,
        },
    ))
}

fn presets(graph: Node, settings: &[(String, Setting)]) -> Vec<Preset> {
    tags(graph, "sbspreset")
        .map(|preset| Preset {
            label: text(preset, "label"),
            values: tags(preset, "presetinput")
                .filter_map(|input| {
                    // the names in presets can be out of date, the numbers are not
                    let (_, setting) = settings.iter().find(|(uid, _)| *uid == text(input, "uid"))?;
                    let value = text(input, "value");
                    let value = match setting.kind {
                        Kind::Picture => return None,
                        Kind::Text => crate::render::Value::Text(value),
                        _ => crate::render::Value::Numbers(numbers(&value)),
                    };
                    Some((setting.id.clone(), value))
                })
                .collect(),
        })
        .collect()
}

fn tags<'a, 'input>(node: Node<'a, 'input>, name: &'static str) -> impl Iterator<Item = Node<'a, 'input>> {
    node.descendants().filter(move |n| n.has_tag_name(name))
}

fn text(node: Node, attribute: &str) -> String {
    node.attribute(attribute).unwrap_or_default().to_string()
}

fn numbers(list: &str) -> Vec<f64> {
    list.split(',').filter_map(|n| n.trim().parse().ok()).filter(|n: &f64| n.is_finite()).collect()
}

/// `dirt` for `assemblies/content/0000/dirt.sbsasm`.
fn name_of(path: &str) -> String {
    let file = path.rsplit('/').next().unwrap_or(path);
    file.strip_suffix(".sbsasm").unwrap_or(file).to_string()
}
