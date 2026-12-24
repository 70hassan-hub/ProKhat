// SPDX-License-Identifier: MIT OR Apache-2.0
//! Vector arrangement in artwork coordinates. Only bounded faces are selectable.
//! Undirected edges are split at crossings and walked once in each direction.
use crate::studio_grid::{generate_layer_geometry, OverlayStack};
use serde::{Deserialize, Serialize};
use std::collections::{BTreeSet, HashMap};
use std::f64::consts::{PI, TAU};

type P = [f64; 2];
type Edge = [usize; 2];
type Ring = Vec<usize>;
const LIMIT: usize = 60_000;
const MAX_FACES: usize = 16_000;

#[derive(Deserialize)]
struct Request {
    stack: OverlayStack,
    #[serde(default)]
    extra: Vec<[f64; 5]>,
    #[serde(default)]
    frame: bool,
}

#[derive(Serialize)]
struct Mesh {
    points: Vec<P>,
    edges: Vec<Edge>,
    faces: Vec<Vec<Ring>>,
}

fn sub(a: P, b: P) -> P { [a[0]-b[0], a[1]-b[1]] }
fn add(a: P, b: P, k: f64) -> P { [a[0]+b[0]*k, a[1]+b[1]*k] }
fn cross(a: P,b: P) -> f64 { a[0]*b[1]-a[1]*b[0] }
fn dot(a: P,b: P) -> f64 { a[0]*b[0]+a[1]*b[1] }
fn len(a: P) -> f64 { a[0].hypot(a[1]) }

struct Sheet { w: f64, h: f64, segments: Vec<[P;2]> }
impl Sheet {
    fn line(&mut self, a:P, b:P) {
        let v = sub(b,a);
        let (mut lo, mut hi) = (0f64, 1f64);
        for (i, max) in [self.w, self.h].into_iter().enumerate() {
            if v[i].abs() < 1e-10 {
                if a[i] < 0. || a[i] > max {return;}
            } else {
                let x = -a[i]/v[i];
                let y = (max-a[i])/v[i];
                lo = lo.max(x.min(y));
                hi = hi.min(x.max(y));
            }
        }
        if hi > lo && (hi-lo)*len(v) > 0.0001 && self.segments.len() <= LIMIT {
            self.segments.push([add(a,v,lo),add(a,v,hi)]);
        }
    }
    fn rect(&mut self,a:P,b:P) {
        self.line(a,[b[0],a[1]]);
        self.line([b[0],a[1]],b);
        self.line(b,[a[0],b[1]]);
        self.line([a[0],b[1]],a);
    }
    fn oval_rect(&mut self, c:P, hw:f64, hh:f64, r:f64, angle:f64) {
        // Chord error below about 0.12 document pixels for regular canvas sizes.
        let n = ((PI*(r/0.96).sqrt()).ceil() as usize).clamp(6,192);
        let (sin,cos) = angle.sin_cos();
        let mut pts = Vec::with_capacity(4*(n+1));
        for (q,(sx,sy)) in [(1.,1.),(-1.,1.),(-1.,-1.),(1.,-1.)].into_iter().enumerate() {
            for i in 0..=n {
                let t = (q as f64 + i as f64/n as f64)*TAU/4.;
                let x = (hw-r)*sx+r*t.cos();
                let y = (hh-r)*sy+r*t.sin();
                pts.push([c[0]+x*cos-y*sin,c[1]+y*cos+x*sin]);
            }
        }
        pts.push(pts[0]);
        for v in pts.windows(2) {self.line(v[0],v[1]);}
    }
    fn circle(&mut self, c:P, r:f64) { self.oval_rect(c,r,r,r,0.); }
}

pub(super) fn build(json:&str, width:u32, height:u32, gap:f32) -> Option<String> {
    if json.len()>1_048_576 || !(1..=32768).contains(&width) || !(1..=32768).contains(&height)
        || !gap.is_finite() {return None;}
    let req:Request = serde_json::from_str(json).ok()?;
    if req.stack.layers.len()>64 || req.extra.len()>256 {return None;}
    let mut s = Sheet {w:width.into(), h:height.into(), segments:vec![]};
    if req.frame { s.rect([0.,0.],[s.w,s.h]); }
    for layer in req.stack.layers.iter().filter(|l| l.visible) {
        if !(0.0..=65536.).contains(&layer.transform.width_px)
            || !(0.0..=65536.).contains(&layer.transform.height_px) {return None;}
        let g=generate_layer_geometry(layer);
        for l in g.primary_lines.iter().chain(&g.accent_lines) {
            s.line([l.x1.into(),l.y1.into()],[l.x2.into(),l.y2.into()]);
        }
        for l in g.polylines {
            for p in l.points.windows(2) {
                s.line([p[0].0.into(),p[0].1.into()],[p[1].0.into(),p[1].1.into()]);
            }
        }
        for v in g.circles {s.circle([v.cx.into(),v.cy.into()],v.radius.into());}
        for v in g.rounded_rects {
            s.oval_rect([v.cx.into(),v.cy.into()],v.width as f64/2.,v.height as f64/2.,
                v.corner_radius.into(),v.rotation_deg.to_radians().into());
        }
        if s.segments.len()>LIMIT {return None;}
    }
    for [kind,x,y,u,v] in req.extra {
        if [x,y,u,v].iter().any(|n| n.abs()>65536.) {return None;}
        match kind as u8 {
            0 => s.line([x,y],[u,v]),
            1 => s.circle([x,y], (x-u).hypot(y-v)),
            2 => s.rect([x,y],[u,v]),
            _ => return None,
        }
    }
    let mesh = arrange(s.segments, f64::from(gap.clamp(0.,6.)).max(0.005))?;
    serde_json::to_string(&mesh).ok()
}

// Spatial welding also closes very small gaps between neighbouring endpoints.
struct Weld {
    radius: f64,
    points: Vec<P>,
    buckets: HashMap<(i32,i32),Vec<usize>>,
}
impl Weld {
    fn vertex(&mut self,p:P) -> usize {
        let x=(p[0]/self.radius).floor() as i32;
        let y=(p[1]/self.radius).floor() as i32;
        let mut best=None;
        let mut distance=self.radius;
        for u in x-1..=x+1 {
            for v in y-1..=y+1 {
                if let Some(ids)=self.buckets.get(&(u,v)) {
                    for &id in ids {
                        let d=len(sub(p,self.points[id]));
                        if d<=distance {distance=d;best=Some(id);}
                    }
                }
            }
        }
        if let Some(id)=best { return id; }
        let id=self.points.len();
        self.points.push(p);
        self.buckets.entry((x,y)).or_default().push(id);
        id
    }
}

fn arrange(mut lines:Vec<[P;2]>, tol:f64) -> Option<Mesh> {
    if lines.len()>LIMIT {return None;}
    for line in &mut lines {if line[0][0]>line[1][0] {line.swap(0,1);}}
    lines.sort_by(|a,b|a[0][0].total_cmp(&b[0][0]));
    let mut split=vec![vec![0.,1.];lines.len()];
    let mut checks=0;
    let mut cuts=0;
    for (i,&[a,b]) in lines.iter().enumerate() {
        let ab=sub(b,a);
        for (j,&[c,d]) in lines.iter().enumerate().skip(i+1) {
            if c[0]>b[0]+tol {break;}
            checks+=1;
            if checks>12_000_000 || cuts>600_000 {return None;}
            if c[1].min(d[1])>a[1].max(b[1])+tol || a[1].min(b[1])>c[1].max(d[1])+tol {continue;}
            let cd=sub(d,c);
            let denom=cross(ab,cd);
            if denom.abs()>1e-10 {
                let t=cross(sub(c,a),cd)/denom;
                let u=cross(sub(c,a),ab)/denom;
                if (0.0..=1.).contains(&t) && (0.0..=1.).contains(&u) {
                    split[i].push(t);
                    split[j].push(u);
                    cuts+=2;
                    continue;
                }
            }
            // T junctions, near misses and endpoints of collinear overlaps.
            for (k,origin,v,p) in [(i,a,ab,c),(i,a,ab,d),(j,c,cd,a),(j,c,cd,b)] {
                let t=dot(sub(p,origin),v)/dot(v,v);
                if t>0. && t<1. && len(sub(p,add(origin,v,t)))<=tol {
                    split[k].push(t);
                    cuts+=1;
                }
            }
        }
    }
    let mut weld=Weld {radius:tol,points:vec![],buckets:HashMap::new()};
    let mut edges=BTreeSet::new();
    for ([a,b],mut ts) in lines.into_iter().zip(split) {
        ts.sort_unstable_by(f64::total_cmp);
        let mut id=weld.vertex(a);
        for t in ts {
            let next=weld.vertex(add(a,sub(b,a),t));
            if id!=next {edges.insert([id.min(next),id.max(next)]);}
            id=next;
        }
        if edges.len()>120_000 || weld.points.len()>100_000 {return None;}
    }
    let points=weld.points;
    let edges:Vec<Edge>=edges.into_iter().collect();
    let mut adj=vec![Vec::new();points.len()];
    // Half-edge i^1 is always the reverse of i.
    let end=|i:usize| edges[i/2][1-i%2];
    for (i,&[a,b]) in edges.iter().enumerate() {
        adj[a].push(i*2);
        adj[b].push(i*2+1);
    }
    let mut next=vec![0usize;edges.len()*2];
    for (id,list) in adj.iter_mut().enumerate() {
        let angle=|e:usize| {let v=sub(points[end(e)],points[id]);v[1].atan2(v[0])};
        list.sort_unstable_by(|a,b|angle(*a).total_cmp(&angle(*b)));
        for (k,&out) in list.iter().enumerate() {
            next[out^1]=list[(k+list.len()-1)%list.len()];
        }
    }
    let mut seen=vec![false;next.len()];
    let mut bounded=vec![];
    let mut holes=vec![];
    for first in 0..next.len() {
        if seen[first] {continue;}
        let mut e=first;
        let mut ring=vec![];
        let mut area=0.;
        while !seen[e] {
            seen[e]=true;
            let a=end(e^1);
            let b=end(e);
            area+=cross(points[a],points[b]);
            ring.push(a);
            e=next[e];
        }
        if area>0.00001 {bounded.push((area,vec![ring]));}
        else if area < -0.00001 {holes.push(ring);}
        if bounded.len()>MAX_FACES {return None;}
    }
    // A disconnected inner contour is a hole of the smallest enclosing face.
    bounded.sort_by(|a,b|a.0.total_cmp(&b.0));
    let mut budget=24_000_000usize;
    for hole in holes {
        let a=points[hole[0]];
        let v=sub(points[hole[1]],a);
        let sample=add(add(a,v,0.5),[-v[1],v[0]],0.00001/len(v));
        for (_,face) in &mut bounded {
            budget=budget.checked_sub(face[0].len())?;
            if inside(sample,&face[0],&points) {face.push(hole);break;}
        }
    }
    Some(Mesh {points,edges,faces:bounded.into_iter().map(|(_,f)|f).collect()})
}

fn inside([x,y]:P,ring:&[usize],points:&[P])->bool {
    let mut hit=false;
    let mut a=points[ring[ring.len()-1]];
    for &id in ring {
        let b=points[id];
        if (a[1]>y)!=(b[1]>y) && x < (b[0]-a[0])*(y-a[1])/(b[1]-a[1])+a[0] {hit=!hit;}
        a=b;
    }
    hit
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::studio_grid::{OverlayKind,OverlayLayer,OverlayTransform};

    #[test]
    fn split_crossing_duplicate_and_open_tail() {
        let mut s=Sheet {w:100.,h:100.,segments:vec![]};
        s.rect([10.,10.],[90.,90.]);
        s.line([50.,0.],[50.,100.]);
        s.line([0.,50.],[100.,50.]);
        s.line([65.,50.],[30.,50.]);
        let mesh=arrange(s.segments,0.01).unwrap();
        assert_eq!(mesh.faces.len(),4);
    }

    #[test]
    fn hole_belongs_to_surrounding_region() {
        let mut s=Sheet {w:200.,h:200.,segments:vec![]};
        s.rect([0.,0.],[200.,200.]);
        s.circle([100.,100.],40.);
        let mesh=arrange(s.segments,0.01).unwrap();
        assert_eq!(mesh.faces.len(),2);
        assert_eq!(mesh.faces[1].len(),2);
    }

    #[test]
    fn near_miss_closes_only_with_gap_enabled() {
        let edges=vec![[[0.,0.],[100.,0.]],[[100.,0.],[100.,100.]],
            [[100.,100.],[0.,100.]],[[0.,100.],[0.,0.5]]];
        assert!(arrange(edges.clone(),0.01).unwrap().faces.is_empty());
        assert_eq!(arrange(edges,0.8).unwrap().faces.len(),1);
    }

    #[test]
    fn all_47_plates_produce_selectable_regions() {
        for plate_id in 1..=47 {
            let layer=OverlayLayer {id:"a".into(),name:"a".into(),visible:true,locked:true,
                snap_enabled:false,snap_radius_px:0.,style:Default::default(),
                transform:OverlayTransform {center_x:1440.,center_y:960.,width_px:1632.,
                    height_px:1632.,rotation_deg:0.},
                kind:OverlayKind::ConstructionPlate {plate_id}};
            let json=serde_json::json!({"stack":{"layers":[layer]}});
            let result=build(&json.to_string(),2880,1920,0.75)
                .unwrap_or_else(||panic!("plate {plate_id} exceeded limits"));
            let value:serde_json::Value=serde_json::from_str(&result).unwrap();
            let faces = value["faces"].as_array().unwrap().len();
            assert!(faces>1,"plate {plate_id}");
            if plate_id == 47 {
                assert!(faces>1_000, "missing intersections in the five-centre grid: {faces}");
            }
        }
    }

    #[test]
    fn custom_kufic_mesh_and_limits() {
        let mut lines=vec![];
        for i in 1..16 {
            let v=i*10;
            lines.push([0,v,0,v,160]);
            lines.push([0,0,v,160,v]);
        }
        let json=serde_json::json!({"stack":{"layers":[]},"frame":true,"extra":lines}).to_string();
        let data=build(&json,160,160,0.).unwrap();
        assert_eq!(serde_json::from_str::<serde_json::Value>(&data).unwrap()["faces"].as_array().unwrap().len(),256);
        assert!(build(&json,0,20,1.).is_none());
        assert!(build("{}",100,100,1.).is_none());
    }
}
